package com.camper.zenithtier.client;

import com.camper.zenithtier.ZenithTierMod;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;

@Environment(EnvType.CLIENT)
public final class ZenithTierClient {
   private static final String API_BASE_URL = "https://api.zefyrinus.xyz";
   private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5L)).build();
   private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(8L);
   private static final Gson GSON = new Gson();
   /** ช่วงห่างระหว่างคำขอพื้นหลัง (nametag, tab list) เดิม 1000 ms */
   private static final long REQUEST_INTERVAL_MS = 250L;
   private static final long LOOKUP_TIMEOUT_SECONDS = 15L;
   private static final long HIT_TTL_MS = 15000L;
   private static final long FAIL_TTL_MS = 30000L;
   private static final long DEFAULT_BACKOFF_MS = 10000L;
   private static final Map<UUID, CompletableFuture<Optional<ZenithTierClient.PlayerTierData>>> IN_FLIGHT = new ConcurrentHashMap<>();
   private static final Map<UUID, ZenithTierClient.CacheEntry> CACHE = new ConcurrentHashMap<>();
   private static final Map<String, Optional<UUID>> NAME_UUID_CACHE = new ConcurrentHashMap<>();
   private static final ScheduledExecutorService SCHEDULER = Executors.newSingleThreadScheduledExecutor(r -> {
      Thread t = new Thread(r, "ZenithTier-Throttle");
      t.setDaemon(true);
      return t;
   });
   private static final Object SLOT_LOCK = new Object();
   private static CompletableFuture<Void> requestTail = CompletableFuture.completedFuture(null);
   private static volatile long blockedUntil = 0L;
   private static final DateTimeFormatter ATTAINED_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

   private ZenithTierClient() {
   }

   public static void invalidate(UUID uuid) {
      if (uuid != null) {
         CACHE.remove(uuid);
      }
   }

   public static void clearCache() {
      CACHE.clear();
   }

   public static CompletableFuture<Boolean> setSelectedMode(UUID uuid, String mode) {
      if (uuid == null) {
         return CompletableFuture.completedFuture(false);
      }

      JsonObject body = new JsonObject();
      if (mode != null && !mode.isBlank() && !mode.equalsIgnoreCase("AUTO")) {
         body.addProperty("selectedMode", mode.toUpperCase(Locale.ROOT));
      } else {
         body.add("selectedMode", null);
      }

      HttpRequest request = HttpRequest.newBuilder()
         .uri(URI.create(API_BASE_URL + "/api/v1/tiers/player/" + uuid + "/selected-mode"))
         .timeout(REQUEST_TIMEOUT)
         .header("Accept", "application/json")
         .header("Content-Type", "application/json")
         .POST(BodyPublishers.ofString(GSON.toJson(body)))
         .build();
      return HTTP_CLIENT.sendAsync(request, BodyHandlers.ofString()).thenApply(response -> {
         boolean ok = response.statusCode() >= 200 && response.statusCode() < 300;
         if (ok) {
            invalidate(uuid);
         } else {
            ZenithTierMod.LOGGER.warn("Selected mode update rejected for {} with HTTP {}", uuid, response.statusCode());
         }

         return ok;
      }).exceptionally(error -> {
         ZenithTierMod.LOGGER.warn("Selected mode update failed for {}: {}", uuid, error.getMessage());
         return false;
      });
   }

   /**
    * หา UUID จริงของผู้เล่นจากชื่อผ่าน Mojang API
    * คืน Optional.empty() ถ้าไม่พบชื่อ (เช่นบัญชี offline) หรือเกิดข้อผิดพลาด
    */
   public static CompletableFuture<Optional<UUID>> resolveUuidByName(String name) {
      if (!hasName(name)) {
         return CompletableFuture.completedFuture(Optional.empty());
      }

      String trimmed = name.trim();
      String key = trimmed.toLowerCase(Locale.ROOT);
      Optional<UUID> cached = NAME_UUID_CACHE.get(key);
      if (cached != null) {
         return CompletableFuture.completedFuture(cached);
      }

      HttpRequest request = HttpRequest.newBuilder()
         .uri(URI.create("https://api.mojang.com/users/profiles/minecraft/" + URLEncoder.encode(trimmed, StandardCharsets.UTF_8)))
         .timeout(REQUEST_TIMEOUT)
         .header("Accept", "application/json")
         .GET()
         .build();
      return HTTP_CLIENT.sendAsync(request, BodyHandlers.ofString()).thenApply(response -> {
         int code = response.statusCode();
         if (code == 200) {
            Optional<UUID> parsed = parseMojangId(response.body());
            if (parsed.isPresent()) {
               NAME_UUID_CACHE.put(key, parsed);
            }

            return parsed;
         }

         if (code == 204 || code == 404) {
            NAME_UUID_CACHE.put(key, Optional.<UUID>empty());
            return Optional.<UUID>empty();
         }

         ZenithTierMod.LOGGER.debug("Mojang name lookup returned HTTP {} for {}", code, trimmed);
         return Optional.<UUID>empty();
      }).exceptionally(error -> Optional.<UUID>empty());
   }

   private static Optional<UUID> parseMojangId(String body) {
      try {
         JsonObject json = GSON.fromJson(body, JsonObject.class);
         if (json == null || !json.has("id") || json.get("id").isJsonNull()) {
            return Optional.empty();
         }

         String raw = json.get("id").getAsString();
         if (raw.length() != 32) {
            return Optional.empty();
         }

         return Optional.of(UUID.fromString(raw.replaceFirst("(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})", "$1-$2-$3-$4-$5")));
      } catch (Exception e) {
         return Optional.empty();
      }
   }

   public static CompletableFuture<Optional<ZenithTierClient.PlayerTierData>> getPlayerTier(UUID uuid) {
      return getPlayerTier(uuid, null);
   }

   /** คำขอพื้นหลัง (nametag, tab list, chat) ใช้คิวตามปกติ */
   public static CompletableFuture<Optional<ZenithTierClient.PlayerTierData>> getPlayerTier(UUID uuid, String expectedUsername) {
      return getCachedPlayerTier(uuid, () -> fetchPlayerTier(uuid, expectedUsername));
   }

   /** คำขอที่ผู้เล่นกดเองจาก /zenithtier: ไม่รอคิว ส่งทันที */
   public static CompletableFuture<Optional<ZenithTierClient.PlayerTierData>> getPlayerTierUrgent(UUID uuid, String username) {
      return getCachedPlayerTier(uuid, () -> fetchPlayerTierUrgent(uuid, username));
   }

   public static CompletableFuture<Optional<ZenithTierClient.PlayerTierData>> getPlayerTierByUsername(UUID uuid, String username) {
      if (!hasName(username)) {
         return CompletableFuture.completedFuture(Optional.empty());
      }

      return getCachedPlayerTier(
         uuid,
         () -> requestTier(byNameUrl(username), uuid, username, false)
            .thenCompose(result -> result.status() == ZenithTierClient.Status.NOT_FOUND && uuid.version() != 3
               ? requestTier(byUuidUrl(uuid), uuid, username, false)
               : CompletableFuture.completedFuture(result))
      );
   }

   /**
    * ค้นผู้เล่นจากชื่อ โดยค้นใน API ด้วยชื่อก่อนทันที
    * ถ้า API ไม่เจอจึงหา UUID จาก Mojang แล้วค้นด้วย UUID อีกรอบ
    */
   public static CompletableFuture<Optional<ZenithTierClient.PlayerTierData>> lookupByName(String name) {
      if (!hasName(name)) {
         return CompletableFuture.completedFuture(Optional.empty());
      }

      String trimmed = name.trim();
      return requestTier(byNameUrl(trimmed), null, trimmed, true)
         .thenCompose(result -> {
            if (result.status() == ZenithTierClient.Status.OK && result.data().isPresent()) {
               return CompletableFuture.completedFuture(result.data());
            }

            return resolveUuidByName(trimmed).thenCompose(found -> {
               if (found.isEmpty()) {
                  return CompletableFuture.completedFuture(Optional.<ZenithTierClient.PlayerTierData>empty());
               }

               UUID uuid = found.get();
               return getCachedPlayerTier(uuid, () -> requestTier(byUuidUrl(uuid), uuid, trimmed, true)).thenApply(data -> data);
            });
         })
         .orTimeout(LOOKUP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
         .exceptionally(error -> Optional.empty());
   }

   private static CompletableFuture<Optional<ZenithTierClient.PlayerTierData>> getCachedPlayerTier(
      UUID uuid, Supplier<CompletableFuture<ZenithTierClient.TierLookupResult>> lookup
   ) {
      if (uuid == null || uuid.getMostSignificantBits() == 0L) {
         return CompletableFuture.completedFuture(Optional.empty());
      }

      ZenithTierClient.CacheEntry cached = CACHE.get(uuid);
      if (cached != null) {
         if (cached.expiresAt() > System.currentTimeMillis()) {
            return CompletableFuture.completedFuture(cached.data());
         }

         CACHE.remove(uuid, cached);
      }

      CompletableFuture<Optional<ZenithTierClient.PlayerTierData>> active = IN_FLIGHT.get(uuid);
      if (active != null) {
         return active;
      }

      CompletableFuture<Optional<ZenithTierClient.PlayerTierData>> request = new CompletableFuture<>();
      CompletableFuture<Optional<ZenithTierClient.PlayerTierData>> existing = IN_FLIGHT.putIfAbsent(uuid, request);
      if (existing != null) {
         return existing;
      }

      try {
         // จำกัดเวลาทั้งคำขอ ไม่ให้หน้าจอค้างที่ "Loading..." ตลอดไป
         CompletableFuture<ZenithTierClient.TierLookupResult> bounded = lookup.get()
            .orTimeout(LOOKUP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .exceptionally(error -> ZenithTierClient.TierLookupResult.failed());

         bounded.<Optional<ZenithTierClient.PlayerTierData>>thenApply(result -> {
            store(uuid, result);
            return result.data();
         }).whenComplete((result, error) -> {
            if (error != null) {
               request.completeExceptionally(error);
            } else {
               request.complete(result);
            }

            IN_FLIGHT.remove(uuid, request);
         });
      } catch (RuntimeException e) {
         IN_FLIGHT.remove(uuid, request);
         request.completeExceptionally(e);
      }

      return request;
   }

   private static boolean hasName(String name) {
      return name != null && !name.isBlank();
   }

   private static String byUuidUrl(UUID uuid) {
      return API_BASE_URL + "/api/v1/tiers/player/" + uuid;
   }

   private static String byNameUrl(String name) {
      String encoded = URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
      return API_BASE_URL + "/api/v1/tiers/player/" + encoded;
   }

   private static CompletableFuture<ZenithTierClient.TierLookupResult> fetchPlayerTier(UUID uuid, String expectedUsername) {
      if (uuid.version() == 3 && hasName(expectedUsername)) {
         return requestTier(byNameUrl(expectedUsername), uuid, expectedUsername, false);
      }

      return requestTier(byUuidUrl(uuid), uuid, expectedUsername, false).thenCompose(result -> {
         if (result.status() == ZenithTierClient.Status.NOT_FOUND && hasName(expectedUsername)) {
            ZenithTierMod.LOGGER.debug("Tier not found by UUID for {}, retrying by username {}", uuid, expectedUsername);
            return requestTier(byNameUrl(expectedUsername), uuid, expectedUsername, false);
         }

         return CompletableFuture.completedFuture(result);
      });
   }

   private static CompletableFuture<ZenithTierClient.TierLookupResult> fetchPlayerTierUrgent(UUID uuid, String username) {
      if (uuid.version() == 3 && hasName(username)) {
         return requestTier(byNameUrl(username), uuid, username, true);
      }

      return requestTier(byUuidUrl(uuid), uuid, username, true).thenCompose(result -> {
         if (result.status() == ZenithTierClient.Status.NOT_FOUND && hasName(username)) {
            return requestTier(byNameUrl(username), uuid, username, true);
         }

         return CompletableFuture.completedFuture(result);
      });
   }

   private static void store(UUID uuid, ZenithTierClient.TierLookupResult result) {
      long ttl;
      switch (result.status()) {
         case OK:
         case NOT_FOUND:
            ttl = HIT_TTL_MS;
            break;
         case RATE_LIMITED:
            ttl = Math.max(FAIL_TTL_MS, result.retryAfterMs());
            break;
         default:
            ttl = FAIL_TTL_MS;
      }

      if (CACHE.size() > 2000) {
         long now = System.currentTimeMillis();
         CACHE.entrySet().removeIf(e -> e.getValue().expiresAt() <= now);
      }

      CACHE.put(uuid, new ZenithTierClient.CacheEntry(result.data(), System.currentTimeMillis() + ttl));
   }

   /** คิวคำขอพื้นหลัง: หน่วงระหว่างคำขอด้วย REQUEST_INTERVAL_MS */
   private static <T> CompletableFuture<T> throttled(Supplier<CompletableFuture<T>> task) {
      synchronized (SLOT_LOCK) {
         CompletableFuture<T> queued = requestTail.<Object>handle((ignored, error) -> null)
            .thenCompose(ignored -> delay(REQUEST_INTERVAL_MS))
            .thenCompose(ignored -> {
               try {
                  return task.get();
               } catch (RuntimeException e) {
                  return CompletableFuture.failedFuture(e);
               }
            });
         requestTail = queued.handle((ignored, error) -> null);
         return queued;
      }
   }

   /** urgent = true จะข้ามคิวและส่งทันที */
   private static <T> CompletableFuture<T> throttled(Supplier<CompletableFuture<T>> task, boolean urgent) {
      if (!urgent) {
         return throttled(task);
      }

      try {
         return task.get();
      } catch (RuntimeException e) {
         return CompletableFuture.failedFuture(e);
      }
   }

   private static CompletableFuture<Void> delay(long delayMs) {
      CompletableFuture<Void> delay = new CompletableFuture<>();
      SCHEDULER.schedule(() -> delay.complete(null), delayMs, TimeUnit.MILLISECONDS);
      return delay;
   }

   private static long retryAfterMs(HttpResponse<?> response) {
      try {
         Optional<String> header = response.headers().firstValue("Retry-After");
         if (header.isPresent()) {
            long seconds = Long.parseLong(header.get().trim());
            return Math.max(1000L, Math.min(seconds * 1000L, 120000L));
         }
      } catch (Exception ignored) {
      }

      return DEFAULT_BACKOFF_MS;
   }

   private static CompletableFuture<ZenithTierClient.TierLookupResult> requestTier(
      String url, UUID requestedUuid, String expectedUsername, boolean urgent
   ) {
      return throttled(() -> {
         long now = System.currentTimeMillis();
         if (now < blockedUntil) {
            return CompletableFuture.completedFuture(ZenithTierClient.TierLookupResult.rateLimited(blockedUntil - now));
         }

         HttpRequest request = HttpRequest.newBuilder().uri(URI.create(url)).timeout(REQUEST_TIMEOUT).GET().header("Accept", "application/json").build();
         return HTTP_CLIENT.sendAsync(request, BodyHandlers.ofString()).thenApply(response -> {
            int code = response.statusCode();
            if (code == 200) {
               return ZenithTierClient.TierLookupResult.of(parseTierResponse(response.body(), requestedUuid, expectedUsername));
            } else if (code == 404) {
               return ZenithTierClient.TierLookupResult.notFound();
            } else if (code == 429) {
               long backoff = retryAfterMs(response);
               blockedUntil = Math.max(blockedUntil, System.currentTimeMillis() + backoff);
               ZenithTierMod.LOGGER.warn("Tier API rate limited (HTTP 429), pausing requests for {} ms", backoff);
               return ZenithTierClient.TierLookupResult.rateLimited(backoff);
            } else {
               ZenithTierMod.LOGGER.warn("Tier API returned HTTP {} for {}", code, url);
               return ZenithTierClient.TierLookupResult.failed();
            }
         }).exceptionally(error -> {
            ZenithTierMod.LOGGER.debug("Tier API request failed for {}: {}", url, error.getMessage());
            return ZenithTierClient.TierLookupResult.failed();
         });
      }, urgent);
   }

   private static Optional<ZenithTierClient.PlayerTierData> parseTierResponse(String body, UUID requestedUuid, String expectedUsername) {
      try {
         JsonObject json = GSON.fromJson(body, JsonObject.class);
         if (json == null) {
            return Optional.empty();
         }

         String username = "";
         String overall = null;
         String region = null;
         String selectedMode = null;

         for (String key : new String[]{"selectedMode", "selected_mode", "displayMode", "display_mode"}) {
            if (json.has(key) && !json.get(key).isJsonNull()) {
               selectedMode = json.get(key).getAsString();
               break;
            }
         }

         for (String key : new String[]{"overall", "overallRank", "overall_rank"}) {
            if (json.has(key) && !json.get(key).isJsonNull()) {
               overall = json.get(key).getAsString();
               break;
            }
         }

         if (json.has("region") && !json.get("region").isJsonNull()) {
            region = json.get("region").getAsString();
         }

         Integer totalPoints = null;
         for (String key : new String[]{"points", "totalPoints", "total_points", "overallPoints", "overall_points"}) {
            if (json.has(key) && json.get(key).isJsonPrimitive()) {
               try {
                  totalPoints = json.get(key).getAsInt();
                  break;
               } catch (Exception ignored) {
               }
            }
         }

         String rankTitle = null;
         for (String key : new String[]{"rankTitle", "rank_title", "overallTitle", "overall_title", "title"}) {
            if (json.has(key) && json.get(key).isJsonPrimitive()) {
               String value = json.get(key).getAsString();
               if (value != null && !value.isBlank()) {
                  rankTitle = value.trim();
                  break;
               }
            }
         }

         Map<String, String> attained = new HashMap<>();
         Map<String, Integer> modePoints = new HashMap<>();

         for (String key : new String[]{
            "attained", "attainedAt", "attained_at", "attainedDate", "attained_date",
            "tierDates", "tier_dates", "achievedAt", "achieved_at", "testDates", "test_dates"
         }) {
            if (json.has(key) && json.get(key).isJsonObject()) {
               for (Entry<String, JsonElement> entry : json.getAsJsonObject(key).entrySet()) {
                  if (entry.getValue().isJsonPrimitive()) {
                     attained.put(entry.getKey().toUpperCase(Locale.ROOT), formatAttained(entry.getValue().getAsString()));
                  }
               }
               break;
            }
         }

         for (String key : new String[]{"tierDetails", "tier_details", "details"}) {
            if (json.has(key) && json.get(key).isJsonObject()) {
               for (Entry<String, JsonElement> entry : json.getAsJsonObject(key).entrySet()) {
                  if (!entry.getValue().isJsonObject()) {
                     continue;
                  }

                  JsonObject detail = entry.getValue().getAsJsonObject();
                  String mode = entry.getKey().toUpperCase(Locale.ROOT);
                  if (detail.has("points") && detail.get("points").isJsonPrimitive()) {
                     try {
                        modePoints.put(mode, detail.get("points").getAsInt());
                     } catch (Exception ignored) {
                     }
                  }

                  for (String dateKey : new String[]{
                     "attainedAt", "attained_at", "attainedDate", "attained_date", "attained",
                     "achievedAt", "achieved_at", "testedAt", "tested_at", "lastTestedAt", "last_tested_at",
                     "testDate", "test_date", "testTime", "test_time", "updatedAt", "updated_at", "createdAt", "created_at", "date"
                  }) {
                     if (detail.has(dateKey) && detail.get(dateKey).isJsonPrimitive()) {
                        attained.putIfAbsent(mode, formatAttained(detail.get(dateKey).getAsString()));
                        break;
                     }
                  }
               }
               break;
            }
         }

         if (json.has("username") && !json.get("username").isJsonNull()) {
            username = json.get("username").getAsString();
         }

         if (expectedUsername != null && !expectedUsername.isBlank() && !expectedUsername.equalsIgnoreCase(username)) {
            ZenithTierMod.LOGGER.warn("Ignoring tier data for API user {} when expecting {}", username, expectedUsername);
            return Optional.empty();
         }

         Map<String, String> tiers = new HashMap<>();
         if (json.has("tiers") && json.get("tiers").isJsonObject()) {
            JsonObject tierObject = json.getAsJsonObject("tiers");
            for (String mode : tierObject.keySet()) {
               if (!tierObject.get(mode).isJsonNull()) {
                  String tier = tierObject.get(mode).getAsString();
                  if (tier != null && !tier.isBlank()) {
                     tiers.put(mode, tier);
                  }
               }
            }
         }

         if (tiers.isEmpty()) {
            return Optional.empty();
         }

         return Optional.of(new ZenithTierClient.PlayerTierData(
            username, requestedUuid, tiers, selectedMode, overall, region, totalPoints, rankTitle, attained, modePoints
         ));
      } catch (Exception e) {
         ZenithTierMod.LOGGER.warn("Tier API JSON parse error for {}", requestedUuid, e);
         return Optional.empty();
      }
   }

   static String formatAttained(String raw) {
      if (raw == null || raw.isBlank()) {
         return raw;
      }

      String value = raw.trim();
      ZoneId zone = ZoneId.systemDefault();

      try {
         return ATTAINED_FORMAT.format(OffsetDateTime.parse(value).atZoneSameInstant(zone));
      } catch (Exception e1) {
         try {
            return ATTAINED_FORMAT.format(Instant.parse(value).atZone(zone));
         } catch (Exception e2) {
            try {
               return ATTAINED_FORMAT.format(LocalDateTime.parse(value).atOffset(ZoneOffset.UTC).atZoneSameInstant(zone));
            } catch (Exception e3) {
               try {
                  long number = Long.parseLong(value);
                  Instant instant = value.length() <= 10 ? Instant.ofEpochSecond(number) : Instant.ofEpochMilli(number);
                  return ATTAINED_FORMAT.format(instant.atZone(zone));
               } catch (Exception e4) {
                  return value;
               }
            }
         }
      }
   }

   @Environment(EnvType.CLIENT)
   private record CacheEntry(Optional<ZenithTierClient.PlayerTierData> data, long expiresAt) {
   }

   @Environment(EnvType.CLIENT)
   public static final class PlayerTierData {
      public final String username;
      public final UUID uuid;
      public final Map<String, String> tiers;
      public final String selectedMode;
      public final String overall;
      public final String region;
      public final Integer points;
      public final String rankTitle;
      public final Map<String, String> attained;
      public final Map<String, Integer> modePoints;

      public PlayerTierData(
         String username,
         UUID uuid,
         Map<String, String> tiers,
         String selectedMode,
         String overall,
         String region,
         Integer points,
         String rankTitle,
         Map<String, String> attained,
         Map<String, Integer> modePoints
      ) {
         this.username = username;
         this.uuid = uuid;
         this.tiers = tiers;
         this.selectedMode = selectedMode;
         this.overall = overall;
         this.region = region;
         this.points = points;
         this.rankTitle = rankTitle;
         this.attained = attained == null ? Map.of() : attained;
         this.modePoints = modePoints == null ? Map.of() : modePoints;
      }

      public PlayerTierData(String username, UUID uuid, Map<String, String> tiers, String selectedMode, String overall, String region) {
         this(username, uuid, tiers, selectedMode, overall, region, null, null, null, null);
      }

      public PlayerTierData(String username, UUID uuid, Map<String, String> tiers, String selectedMode, String overall) {
         this(username, uuid, tiers, selectedMode, overall, null);
      }

      public PlayerTierData(String username, UUID uuid, Map<String, String> tiers) {
         this(username, uuid, tiers, null, null, null);
      }

      public PlayerTierData(String username, UUID uuid, Map<String, String> tiers, String selectedMode) {
         this(username, uuid, tiers, selectedMode, null, null);
      }
   }

   @Environment(EnvType.CLIENT)
   private static enum Status {
      OK,
      NOT_FOUND,
      FAILED,
      RATE_LIMITED
   }

   @Environment(EnvType.CLIENT)
   private static final class TierLookupResult {
      private final Optional<ZenithTierClient.PlayerTierData> data;
      private final ZenithTierClient.Status status;
      private final long retryAfterMs;

      private TierLookupResult(Optional<ZenithTierClient.PlayerTierData> data, ZenithTierClient.Status status, long retryAfterMs) {
         this.data = data;
         this.status = status;
         this.retryAfterMs = retryAfterMs;
      }

      static ZenithTierClient.TierLookupResult of(Optional<ZenithTierClient.PlayerTierData> data) {
         return new ZenithTierClient.TierLookupResult(data, ZenithTierClient.Status.OK, 0L);
      }

      static ZenithTierClient.TierLookupResult notFound() {
         return new ZenithTierClient.TierLookupResult(Optional.empty(), ZenithTierClient.Status.NOT_FOUND, 0L);
      }

      static ZenithTierClient.TierLookupResult failed() {
         return new ZenithTierClient.TierLookupResult(Optional.empty(), ZenithTierClient.Status.FAILED, 0L);
      }

      static ZenithTierClient.TierLookupResult rateLimited(long retryAfterMs) {
         return new ZenithTierClient.TierLookupResult(Optional.empty(), ZenithTierClient.Status.RATE_LIMITED, retryAfterMs);
      }

      Optional<ZenithTierClient.PlayerTierData> data() {
         return this.data;
      }

      ZenithTierClient.Status status() {
         return this.status;
      }

      long retryAfterMs() {
         return this.retryAfterMs;
      }
   }
}