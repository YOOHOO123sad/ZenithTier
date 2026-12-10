package com.camper.zenithtier.client;

import com.camper.zenithtier.ZenithTierMod;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.FontDescription.Resource;
import net.minecraft.network.chat.HoverEvent.ShowText;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;

@Environment(EnvType.CLIENT)
public class ZenithTierRenderer {
   private static final Map<UUID, ZenithTierClient.PlayerTierData> CACHE = new ConcurrentHashMap<>();
   private static final Map<String, UUID> NAME_INDEX = new ConcurrentHashMap<>();
   private static final Map<UUID, Long> LAST_REQUEST = new ConcurrentHashMap<>();
   private static final Map<UUID, Long> REQUEST_VERSIONS = new ConcurrentHashMap<>();
   private static final long REQUEST_COOLDOWN = 5000L;
   private static final long RETRY_AFTER_FAILURE_MS = 3000L;
   private static final Map<UUID, Long> FAILED_AT = new ConcurrentHashMap<>();
   private static final Map<UUID, Integer> EMPTY_STREAK = new ConcurrentHashMap<>();
   private static final int EMPTY_BEFORE_CLEAR = 3;
   private static final String TIER_MARK = "zenithtier";
   private static final Gson CACHE_GSON = new GsonBuilder().setPrettyPrinting().create();
   private static final Path CACHE_FILE = Path.of("config", "zenith-tier-mod-cache.json");
   private static final ScheduledExecutorService CACHE_WRITER = Executors.newSingleThreadScheduledExecutor(r -> {
      Thread thread = new Thread(r, "ZenithTier-cache-writer");
      thread.setDaemon(true);
      return thread;
   });
   private static final AtomicBoolean SAVE_QUEUED = new AtomicBoolean(false);
   private static volatile ZenithTierRenderer.ServerTierProvider serverTiers = uuid -> null;
   private static final Resource ZENITH_FONT = new Resource(Identifier.fromNamespaceAndPath("zenith-tier-mod", "zenith"));
   private static final int DIVIDER_COLOR = 8421504;
   private static final String DIVIDER_TEXT = " | ";
   private static final Pattern VALID_TIER_PATTERN = Pattern.compile("R?(?:HT|LT)[1-5]", 2);
   private static final List<String> MODE_ORDER = List.of("MACEPVP", "CPVP", "SPVP", "AXEPVP", "UHC", "CART", "SPEARMACE", "SMP", "DIASMP", "DIAPOT", "NETHPOT");
   private static final Map<String, String> MODE_LABELS = Map.ofEntries(
      Map.entry("CPVP", "Vanilla"),
      Map.entry("SPVP", "Sword"),
      Map.entry("MACEPVP", "Mace"),
      Map.entry("AXEPVP", "Axe"),
      Map.entry("SPEARMACE", "Spearmace"),
      Map.entry("CART", "Cart"),
      Map.entry("DIAPOT", "Diamond Pot"),
      Map.entry("NETHPOT", "Neth Pot"),
      Map.entry("DIASMP", "Dia SMP")
   );
   private static boolean registered = false;
   private static final Map<String, Integer> TIER_COLORS = Map.ofEntries(
      Map.entry("HT1", 15252026),
      Map.entry("LT1", 14005077),
      Map.entry("HT2", 12899303),
      Map.entry("LT2", 10528690),
      Map.entry("HT3", 16293722),
      Map.entry("LT3", 13007682),
      Map.entry("HT4", 10852287),
      Map.entry("LT4", 10195124),
      Map.entry("HT5", 11773900),
      Map.entry("LT5", 10195124)
   );

   public static void setServerTierProvider(ZenithTierRenderer.ServerTierProvider provider) {
      serverTiers = provider == null ? uuid -> null : provider;
   }

   public static void loadCache() {
      try {
         if (!Files.exists(CACHE_FILE)) {
            return;
         }

         ZenithTierRenderer.DiskCache disk = (ZenithTierRenderer.DiskCache)CACHE_GSON.fromJson(Files.readString(CACHE_FILE), ZenithTierRenderer.DiskCache.class);
         if (disk == null || disk.entries == null) {
            return;
         }

         for (Entry<String, ZenithTierRenderer.CacheEntry> entry : disk.entries.entrySet()) {
            try {
               UUID uuid = UUID.fromString(entry.getKey());
               ZenithTierRenderer.CacheEntry cached = entry.getValue();
               if (cached != null && cached.tiers != null && !cached.tiers.isEmpty()) {
                  String username = cached.username != null ? cached.username : "";
                  CACHE.put(uuid, new ZenithTierClient.PlayerTierData(username, uuid, cached.tiers, cached.selectedMode, cached.overall));
                  indexName(uuid, username);
               }
            } catch (Exception var6) {
            }
         }

         System.out.println("[ZenithTier] Loaded " + CACHE.size() + " cached tiers from disk");
      } catch (Exception var7) {
         System.err.println("[ZenithTier] Failed to load tier cache: " + var7.getMessage());
      }
   }

   public static void saveCache() {
      try {
         Files.createDirectories(CACHE_FILE.getParent());
         Map<String, ZenithTierRenderer.CacheEntry> entries = new HashMap<>();

         for (Entry<UUID, ZenithTierClient.PlayerTierData> entry : CACHE.entrySet()) {
            ZenithTierClient.PlayerTierData data = entry.getValue();
            if (data != null && data.tiers != null && !data.tiers.isEmpty()) {
               entries.put(entry.getKey().toString(), new ZenithTierRenderer.CacheEntry(data.username, data.tiers, data.selectedMode, data.overall));
            }
         }

         ZenithTierRenderer.DiskCache disk = new ZenithTierRenderer.DiskCache();
         disk.entries = entries;
         Files.writeString(CACHE_FILE, CACHE_GSON.toJson(disk));
      } catch (Exception var4) {
         System.err.println("[ZenithTier] Failed to save tier cache: " + var4.getMessage());
      }
   }

   private static void scheduleSave() {
      if (SAVE_QUEUED.compareAndSet(false, true)) {
         CACHE_WRITER.schedule(() -> {
            SAVE_QUEUED.set(false);
            saveCache();
         }, 3L, TimeUnit.SECONDS);
      }
   }

   public static void register() {
      if (!registered) {
         registered = true;
         loadCache();
         Runtime.getRuntime().addShutdownHook(new Thread(ZenithTierRenderer::saveCache));
         System.out.println("[ZenithTier] Renderer initialized!");
         System.out.println("[ZenithTier] tier colors: MCTiers v2");
      }
   }

   public static void clearSession() {
      LAST_REQUEST.clear();
      REQUEST_VERSIONS.clear();
   }

   public static void clearCache() {
      CACHE.clear();
      NAME_INDEX.clear();
      LAST_REQUEST.clear();
      REQUEST_VERSIONS.clear();
      FAILED_AT.clear();
      EMPTY_STREAK.clear();

      try {
         Files.deleteIfExists(CACHE_FILE);
      } catch (Exception var1) {
         System.err.println("[ZenithTier] Failed to delete tier cache: " + var1.getMessage());
      }
   }

   public static void forgetPlayer(UUID uuid) {
      if (uuid != null) {
         LAST_REQUEST.remove(uuid);
         REQUEST_VERSIONS.remove(uuid);
         FAILED_AT.remove(uuid);
         EMPTY_STREAK.remove(uuid);
         CACHE.remove(uuid);
      }
   }

   public static void loadPlayer(UUID uuid) {
      loadPlayer(uuid, null);
   }

   public static void refreshPlayer(UUID uuid, String username) {
      if (uuid != null) {
         LAST_REQUEST.remove(uuid);
         ZenithTierClient.invalidate(uuid);
         loadPlayer(uuid, username);
      }
   }

   public static void loadPlayer(UUID uuid, String username) {
      if (uuid != null) {
         long now = System.currentTimeMillis();
         Long last = LAST_REQUEST.get(uuid);
         if (last != null) {
            boolean failedWithoutData = FAILED_AT.containsKey(uuid) && !CACHE.containsKey(uuid);
            long wait = failedWithoutData ? 3000L : 5000L;
            if (now - last < wait) {
               return;
            }
         }

         LAST_REQUEST.put(uuid, now);
         long requestVersion = REQUEST_VERSIONS.merge(uuid, 1L, Long::sum);
         ZenithTierClient.getPlayerTier(uuid, username).thenAccept(result -> {
            if (Long.valueOf(requestVersion).equals(REQUEST_VERSIONS.get(uuid))) {
               if (result.isEmpty()) {
                  FAILED_AT.put(uuid, now);
               } else {
                  FAILED_AT.remove(uuid);
                  applyFreshTier(uuid, result.get());
               }
            }
         }).exceptionally(error -> {
            FAILED_AT.put(uuid, now);
            System.err.println("[ZenithTier] Failed to load tier for " + uuid);
            return null;
         });
      }
   }

   /**
    * อัปเดต cache จากผลล่าสุดของ API
    * - เขียน cache ในความจำเสมอ เพื่อให้ข้อมูลเป็นปัจจุบัน
    * - log และเขียนไฟล์ cache เฉพาะเมื่อ tier หรือโหมดที่เลือกเปลี่ยนจริง
    *   (เดิมเปรียบเทียบ selectedMode/overall ที่มี null กับค่าว่างสลับกัน ทำให้ log และบันทึกซ้ำทั้งที่ tier เท่าเดิม)
    */
   private static void applyFreshTier(UUID uuid, ZenithTierClient.PlayerTierData fresh) {
      if (fresh != null) {
         ZenithTierClient.PlayerTierData old = CACHE.get(uuid);
         String name = fresh.username != null ? fresh.username : uuid.toString();
         if (fresh.tiers != null && !fresh.tiers.isEmpty()) {
            EMPTY_STREAK.remove(uuid);
            CACHE.put(uuid, new ZenithTierClient.PlayerTierData(fresh.username, uuid, fresh.tiers, fresh.selectedMode, fresh.overall));
            indexName(uuid, fresh.username);
            boolean tiersChanged = old == null || !Objects.equals(old.tiers, fresh.tiers);
            boolean metaChanged = old == null
               || !Objects.equals(normalize(old.selectedMode), normalize(fresh.selectedMode))
               || !Objects.equals(normalize(old.overall), normalize(fresh.overall));
            if (tiersChanged) {
               System.out.println("[ZenithTier] tier update for " + name + ": " + (old == null ? "(none)" : old.tiers) + " -> " + fresh.tiers);
            }

            if (tiersChanged || metaChanged) {
               scheduleSave();
            }
         } else {
            int streak = EMPTY_STREAK.merge(uuid, 1, Integer::sum);
            if (old != null && streak >= EMPTY_BEFORE_CLEAR) {
               CACHE.remove(uuid);
               EMPTY_STREAK.remove(uuid);
               scheduleSave();
               System.out.println("[ZenithTier] " + name + " has no tiers anymore; cleared");
            }
         }
      }
   }

   private static String normalize(String value) {
      return value == null || value.isBlank() ? null : value.trim().toUpperCase(Locale.ROOT);
   }

   public static void cachePlayerTier(ZenithTierClient.PlayerTierData data) {
      if (data != null && data.uuid != null && data.tiers != null && !data.tiers.isEmpty()) {
         CACHE.put(data.uuid, data);
         indexName(data.uuid, data.username);
         scheduleSave();
      }
   }

   public static void updateSelectedMode(UUID uuid, String username, String mode) {
      ZenithTierClient.PlayerTierData data = getTierData(uuid, username);
      if (data != null) {
         ZenithTierClient.PlayerTierData updated = new ZenithTierClient.PlayerTierData(
            data.username, data.uuid, data.tiers, mode, data.overall, data.region, data.points, data.rankTitle, data.attained, data.modePoints
         );
         CACHE.put(data.uuid, updated);
         scheduleSave();
      }
   }

   private static String nameKey(String name) {
      return name != null && !name.isBlank() ? name.trim().toLowerCase(Locale.ROOT) : null;
   }

   private static void indexName(UUID uuid, String name) {
      String key = nameKey(name);
      if (key != null && uuid != null) {
         NAME_INDEX.putIfAbsent(key, uuid);
      }
   }

   public static UUID getTierUuid(Player player) {
      if (player == null) {
         return null;
      } else {
         Minecraft client = Minecraft.getInstance();
         return client.player == player && client.getUser().getProfileId() != null ? client.getUser().getProfileId() : player.getUUID();
      }
   }

   public static ZenithTierClient.PlayerTierData getTierData(UUID uuid) {
      return uuid == null ? null : CACHE.get(uuid);
   }

   public static ZenithTierClient.PlayerTierData getTierData(UUID uuid, String name) {
      ZenithTierClient.PlayerTierData direct = getTierData(uuid);
      if (direct != null) {
         return direct;
      } else {
         String key = nameKey(name);
         if (key == null) {
            return null;
         } else {
            UUID byName = NAME_INDEX.get(key);
            if (byName == null) {
               return null;
            } else {
               ZenithTierClient.PlayerTierData data = CACHE.get(byName);
               return data != null && data.username != null && data.username.trim().equalsIgnoreCase(name.trim()) ? data : null;
            }
         }
      }
   }

   private static boolean isLocalPlayer(UUID playerUuid, String playerName) {
      Minecraft client = Minecraft.getInstance();
      if (client.player == null) {
         return false;
      } else if (playerUuid == null || !playerUuid.equals(getTierUuid(client.player)) && !playerUuid.equals(client.player.getUUID())) {
         String me = nameKey(client.player.getGameProfile().name());
         String other = nameKey(playerName);
         return me != null && me.equals(other);
      } else {
         return true;
      }
   }

   public static boolean hasTier(UUID uuid) {
      ZenithTierClient.PlayerTierData data = getTierData(uuid);
      return data != null && data.tiers != null && !data.tiers.isEmpty();
   }

   public static boolean isLoading(UUID uuid) {
      return uuid != null && !CACHE.containsKey(uuid) && LAST_REQUEST.containsKey(uuid);
   }

   public static boolean containsZenithTier(Component component) {
      return hasTierMark(component);
   }

   public static boolean containsTierLabel(Component component) {
      return containsZenithTier(component);
   }

   private static boolean hasTierMark(Component component) {
      if (component == null) {
         return false;
      } else if ("zenithtier".equals(component.getStyle().getInsertion())) {
         return true;
      } else {
         for (Component sibling : component.getSiblings()) {
            if (hasTierMark(sibling)) {
               return true;
            }
         }

         if (component.getContents() instanceof TranslatableContents translatable) {
            for (Object arg : translatable.getArgs()) {
               if (arg instanceof Component argComp && hasTierMark(argComp)) {
                  return true;
               }
            }
         }

         return false;
      }
   }

   public static int findUsernameIndex(String text, String username) {
      if (text != null && username != null && !text.isEmpty() && !username.isEmpty()) {
         int index = 0;

         while ((index = text.indexOf(username, index)) != -1) {
            if (isWordBoundaryMatch(text, index, username.length())) {
               return index;
            }

            index += username.length();
         }

         return -1;
      } else {
         return -1;
      }
   }

   private static boolean isWordBoundaryMatch(String text, int start, int length) {
      if (start > 0) {
         char prev = text.charAt(start - 1);
         if (Character.isLetterOrDigit(prev) || prev == '_') {
            return false;
         }
      }

      int end = start + length;
      if (end < text.length()) {
         char next = text.charAt(end);
         if (Character.isLetterOrDigit(next) || next == '_') {
            return false;
         }
      }

      return true;
   }

   public static String modeDisplayName(String mode) {
      return mode == null ? "" : MODE_LABELS.getOrDefault(mode.toUpperCase(Locale.ROOT), mode);
   }

   public static Component createWorldNametag(UUID uuid, Component playerNametag) {
      if (!ZenithTierSettings.isTierDisplayEnabled()) {
         return playerNametag;
      } else {
         ZenithTierClient.PlayerTierData data = getTierData(uuid);
         return !hasTier(uuid) ? playerNametag : createSelectedNametag(data, playerNametag, uuid, 1);
      }
   }

   public static Component createNametag(ZenithTierClient.PlayerTierData data, Component playerNametag) {
      return createNametag(data, playerNametag, Integer.MAX_VALUE);
   }

   public static Component createNametag(ZenithTierClient.PlayerTierData data, Component playerNametag, int maxTiers) {
      return createNametag(data, playerNametag, maxTiers, null);
   }

   public static Component createNametag(ZenithTierClient.PlayerTierData data, Component playerNametag, int maxTiers, Integer playerNameColor) {
      if (data != null && data.tiers != null && !data.tiers.isEmpty() && maxTiers > 0) {
         if (playerNametag == null) {
            playerNametag = Component.literal("");
         }

         MutableComponent result = Component.literal("").withStyle(style -> style.withInsertion("zenithtier"));
         if (playerNameColor == null) {
            result.append(playerNametag);
         } else {
            result.append(playerNametag.copy().withStyle(style -> style.withColor(TextColor.fromRgb(playerNameColor))));
         }

         boolean first = true;

         for (String mode : sortedVisibleModes(data.tiers).stream().limit(maxTiers).toList()) {
            String tier = findTier(data.tiers, mode);
            if (tier != null && !tier.isEmpty()) {
               if (!first) {
                  result.append(divider());
               } else {
                  result.append(Component.literal(" "));
               }

               first = false;
               String icon = modeIcon(mode);
               if (!icon.isEmpty()) {
                  result.append(Component.literal(icon).withStyle(style -> style.withFont(ZENITH_FONT)));
               }

               result.append(createTierComponent(tier));
            }
         }

         return result;
      } else {
         return playerNametag;
      }
   }

   public static Component createSelectedModNametag(ZenithTierClient.PlayerTierData data, Component playerNametag, UUID playerUuid) {
      if (playerNametag == null) {
         playerNametag = Component.empty();
      }

      if (data != null && data.tiers != null && !data.tiers.isEmpty()) {
         String mode = getDisplayMode(data, playerUuid);
         if (mode == null) {
            return playerNametag;
         } else {
            String tier = findTier(data.tiers, mode);
            return (Component)(tier != null && !tier.isBlank()
               ? Component.empty().withStyle(style -> style.withInsertion("zenithtier")).append(buildBadge(mode, tier)).append(divider()).append(playerNametag)
               : playerNametag);
         }
      } else {
         return playerNametag;
      }
   }

   public static Component createBadgePrefix(ZenithTierClient.PlayerTierData data, UUID uuid) {
      if (data != null && data.tiers != null && !data.tiers.isEmpty()) {
         String mode = getDisplayMode(data, uuid);
         if (mode == null) {
            return null;
         } else {
            String tier = findTier(data.tiers, mode);
            return tier != null && !tier.isBlank()
               ? Component.empty().withStyle(style -> style.withInsertion("zenithtier")).append(buildBadge(mode, tier)).append(divider())
               : null;
         }
      } else {
         return null;
      }
   }

   public static Component createTextBadgePrefix(ZenithTierClient.PlayerTierData data, UUID playerUuid) {
      if (data != null && data.tiers != null && !data.tiers.isEmpty()) {
         String mode = getDisplayMode(data, playerUuid);
         if (mode == null) {
            return null;
         } else {
            String tier = findTier(data.tiers, mode);
            return tier != null && !tier.isBlank()
               ? Component.empty().withStyle(style -> style.withInsertion("zenithtier")).append(buildBadge(mode, tier)).append(divider())
               : null;
         }
      } else {
         return null;
      }
   }

   public static Component createSelectedNametag(ZenithTierClient.PlayerTierData data, Component playerNametag, UUID playerUuid, int maxTiers) {
      if (playerNametag == null) {
         playerNametag = Component.empty();
      }

      MutableComponent result = Component.empty().withStyle(style -> style.withInsertion("zenithtier"));
      boolean hasAnyTier = false;
      String mode = getDisplayMode(data, playerUuid);
      if (mode != null) {
         String tier = findTier(data.tiers, mode);
         if (tier != null && !tier.isBlank()) {
            result.append(buildBadge(mode, tier));
            hasAnyTier = true;
         }
      }

      ZenithTierRenderer.ServerTier server = serverTiers.tierFor(playerUuid);
      if (server != null && server.mode() != null && server.tier() != null && !server.tier().isBlank()) {
         if (hasAnyTier) {
            result.append(divider());
         }

         result.append(buildBadge(server.mode(), server.tier()));
         hasAnyTier = true;
      }

      if (!hasAnyTier) {
         return playerNametag;
      } else {
         result.append(divider());
         result.append(playerNametag);
         return result;
      }
   }

   private static MutableComponent divider() {
      return Component.literal(" | ").withStyle(style -> style.withColor(TextColor.fromRgb(8421504)));
   }

   private static MutableComponent buildBadge(String mode, String tier) {
      MutableComponent badge = Component.empty();
      String icon = modeIcon(mode);
      if (!icon.isEmpty()) {
         badge.append(Component.literal(icon).withStyle(style -> style.withFont(ZENITH_FONT).withColor(TextColor.fromRgb(16777215))));
         badge.append(Component.literal(" "));
      }

      badge.append(createTierComponent(tier));
      return badge;
   }

   public static String getDisplayMode(ZenithTierClient.PlayerTierData data, UUID playerUuid) {
      if (data != null && data.tiers != null && !data.tiers.isEmpty()) {
         if (isLocalPlayer(playerUuid, data.username)) {
            String localMode = ZenithTierSettings.getSelectedMode();
            if (!"AUTO".equalsIgnoreCase(localMode) && isVisibleMode(data.tiers, localMode)) {
               return localMode;
            }
         }

         if (data.selectedMode != null && isVisibleMode(data.tiers, data.selectedMode)) {
            return data.selectedMode;
         } else {
            return "OFF".equals(ZenithTierSettings.getHighestTierMode()) ? null : getBestMode(data.tiers);
         }
      } else {
         return null;
      }
   }

   public static Component createTierOnly(ZenithTierClient.PlayerTierData data, int maxTiers) {
      return createNametag(data, Component.literal(""), maxTiers);
   }

   public static Component createChatTier(ZenithTierClient.PlayerTierData data, Component message, String username) {
      return formatChatMessage(data, message, Map.of(), username);
   }

   public static Component formatChatMessage(
      ZenithTierClient.PlayerTierData senderData, Component message, Map<String, ZenithTierClient.PlayerTierData> mentionedPlayers, String senderUsername
   ) {
      if (message == null) {
         return null;
      } else {
         Component processed = message;
         if (mentionedPlayers != null && !mentionedPlayers.isEmpty()) {
            processed = injectMentionsIntoComponent(message, mentionedPlayers);
         }

         if (senderData != null && senderData.tiers != null && !senderData.tiers.isEmpty()) {
            String bestMode = getDisplayMode(senderData, senderData.uuid);
            if (bestMode != null) {
               String tier = findTier(senderData.tiers, bestMode);
               if (tier != null && !tier.isEmpty()) {
                  Component senderBadge = buildPrefixTierBadge(bestMode, tier, senderData);
                  MutableComponent combined = Component.empty();
                  combined.append(senderBadge);
                  combined.append(processed);
                  return combined;
               }
            }
         }

         return processed;
      }
   }

   public static Component buildPrefixTierBadge(String mode, String tier) {
      return buildPrefixTierBadge(mode, tier, null);
   }

   public static Component buildPrefixTierBadge(String mode, String tier, ZenithTierClient.PlayerTierData data) {
      MutableComponent badge = Component.empty();
      String icon = modeIcon(mode);
      if (!icon.isEmpty()) {
         badge.append(Component.literal(icon).withStyle(style -> style.withFont(ZENITH_FONT).withColor(TextColor.fromRgb(16777215))));
         badge.append(Component.literal(" "));
      }

      badge.append(createTierComponent(tier));
      badge.append(divider());
      if (data != null && data.tiers != null && !data.tiers.isEmpty()) {
         badge = badge.withStyle(style -> style.withHoverEvent(new ShowText(buildTierTooltip(data))));
      }

      return badge;
   }

   public static Component buildChatTierBadge(String mode, String tier) {
      return buildPrefixTierBadge(mode, tier, null);
   }

   public static List<Component> buildTierTooltipLines(ZenithTierClient.PlayerTierData data) {
      List<Component> lines = new ArrayList<>();
      if (data != null && data.tiers != null && !data.tiers.isEmpty()) {
         String title = data.username != null && !data.username.isEmpty() ? data.username : "Player";
         lines.add(Component.literal(title).withStyle(style -> style.withColor(TextColor.fromRgb(16777215)).withBold(true)));

         for (String mode : sortedVisibleModes(data.tiers)) {
            String tier = findTier(data.tiers, mode);
            MutableComponent line = Component.literal("");
            line.append(Component.literal(modeDisplayName(mode) + " ").withStyle(style -> style.withColor(TextColor.fromRgb(11184810))));
            line.append(createTierComponent(tier));
            lines.add(line);
         }

         return lines;
      } else {
         return lines;
      }
   }

   public static Component buildTierTooltip(ZenithTierClient.PlayerTierData data) {
      List<Component> lines = buildTierTooltipLines(data);
      MutableComponent result = Component.literal("");

      for (int i = 0; i < lines.size(); i++) {
         if (i > 0) {
            result.append(Component.literal("\n"));
         }

         result.append(lines.get(i));
      }

      return result;
   }

   private static List<ZenithTierRenderer.MentionMatch> findMentionMatches(String text, Map<String, ZenithTierClient.PlayerTierData> mentionedPlayers) {
      List<ZenithTierRenderer.MentionMatch> matches = new ArrayList<>();
      if (text != null && !text.isEmpty() && mentionedPlayers != null && !mentionedPlayers.isEmpty()) {
         for (Entry<String, ZenithTierClient.PlayerTierData> entry : mentionedPlayers.entrySet()) {
            String key = entry.getKey();
            ZenithTierClient.PlayerTierData data = entry.getValue();
            if (key != null && !key.isEmpty() && data != null && data.tiers != null && !data.tiers.isEmpty()) {
               String bestMode = getDisplayMode(data, data.uuid);
               if (bestMode != null) {
                  String tier = findTier(data.tiers, bestMode);
                  if (tier != null && !tier.isEmpty()) {
                     int index = 0;
                     String lowerText = text.toLowerCase(Locale.ROOT);
                     String lowerKey = key.toLowerCase(Locale.ROOT);

                     while ((index = lowerText.indexOf(lowerKey, index)) != -1) {
                        int start = index;
                        int end = index + key.length();
                        boolean validBoundary = true;
                        if (!key.startsWith("@") && index > 0) {
                           char prev = text.charAt(index - 1);
                           if (Character.isLetterOrDigit(prev) || prev == '_' || prev == '@') {
                              validBoundary = false;
                           }
                        }

                        if (end < text.length()) {
                           char next = text.charAt(end);
                           if (Character.isLetterOrDigit(next) || next == '_') {
                              validBoundary = false;
                           }
                        }

                        if (validBoundary) {
                           boolean overlap = false;

                           for (ZenithTierRenderer.MentionMatch existing : matches) {
                              if (Math.max(start, existing.start) < Math.min(end, existing.end)) {
                                 overlap = true;
                                 break;
                              }
                           }

                           if (!overlap) {
                              matches.add(new ZenithTierRenderer.MentionMatch(start, end, bestMode, tier, data));
                           }
                        }

                        index += key.length();
                     }
                  }
               }
            }
         }

         matches.sort(Comparator.comparingInt(m -> m.start));
         return matches;
      } else {
         return matches;
      }
   }

   public static Component injectMentionsIntoComponent(Component comp, Map<String, ZenithTierClient.PlayerTierData> mentionedPlayers) {
      if (comp == null) {
         return null;
      } else {
         Style style = comp.getStyle();
         ComponentContents contents = comp.getContents();
         MutableComponent newComp = null;
         if (contents instanceof PlainTextContents plain) {
            String text = plain.text();
            List<ZenithTierRenderer.MentionMatch> matches = findMentionMatches(text, mentionedPlayers);
            if (!matches.isEmpty()) {
               newComp = Component.empty();
               int cursor = 0;

               for (ZenithTierRenderer.MentionMatch match : matches) {
                  if (match.start > cursor) {
                     newComp.append(Component.literal(text.substring(cursor, match.start)).setStyle(style));
                  }

                  newComp.append(buildPrefixTierBadge(match.mode, match.tier, match.data));
                  newComp.append(Component.literal(text.substring(match.start, match.end)).setStyle(style));
                  cursor = match.end;
               }

               if (cursor < text.length()) {
                  newComp.append(Component.literal(text.substring(cursor)).setStyle(style));
               }
            }
         } else if (contents instanceof TranslatableContents translatable) {
            Object[] args = translatable.getArgs();
            Object[] newArgs = new Object[args.length];
            boolean modified = false;

            for (int i = 0; i < args.length; i++) {
               Object arg = args[i];
               if (arg instanceof Component argComp) {
                  Component newArg = injectMentionsIntoComponent(argComp, mentionedPlayers);
                  newArgs[i] = newArg;
                  if (newArg != argComp) {
                     modified = true;
                  }
               } else {
                  newArgs[i] = arg;
               }
            }

            if (modified) {
               newComp = Component.translatableWithFallback(translatable.getKey(), translatable.getFallback(), newArgs).setStyle(style);
            }
         }

         if (newComp == null) {
            newComp = MutableComponent.create(contents).setStyle(style);
         }

         for (Component sibling : comp.getSiblings()) {
            newComp.append(injectMentionsIntoComponent(sibling, mentionedPlayers));
         }

         return newComp;
      }
   }

   private static boolean isVisibleMode(Map<String, String> tiers, String mode) {
      String tier = findTier(tiers, mode);
      return tier != null && !tier.isBlank() ? ZenithTierSettings.isShowRetired() || !tier.trim().toUpperCase(Locale.ROOT).startsWith("R") : false;
   }

   private static List<String> sortedVisibleModes(Map<String, String> tiers) {
      List<String> modes = new ArrayList<>();

      for (String mode : tiers.keySet()) {
         if (isVisibleMode(tiers, mode)) {
            modes.add(mode);
         }
      }

      modes.sort((left, right) -> {
         String leftTier = findTier(tiers, left);
         String rightTier = findTier(tiers, right);
         int rankCompare = Integer.compare(getTierRank(leftTier), getTierRank(rightTier));
         if (rankCompare != 0) {
            return rankCompare;
         } else {
            int leftOrder = MODE_ORDER.indexOf(left.toUpperCase(Locale.ROOT));
            int rightOrder = MODE_ORDER.indexOf(right.toUpperCase(Locale.ROOT));
            int leftWeight = leftOrder >= 0 ? leftOrder : Integer.MAX_VALUE;
            int rightWeight = rightOrder >= 0 ? rightOrder : Integer.MAX_VALUE;
            return leftWeight != rightWeight ? Integer.compare(leftWeight, rightWeight) : left.compareToIgnoreCase(right);
         }
      });
      return modes;
   }

   private static String getBestMode(Map<String, String> tiers) {
      return tiers.keySet()
         .stream()
         .filter(mode -> isVisibleMode(tiers, mode))
         .min(Comparator.<String>comparingInt(mode -> getTierRank(findTier(tiers, mode))).thenComparingInt(mode -> {
            int index = MODE_ORDER.indexOf(mode.toUpperCase(Locale.ROOT));
            return index < 0 ? Integer.MAX_VALUE : index;
         }))
         .orElse(null);
   }

   private static int getTierRank(String tier) {
      if (tier != null && VALID_TIER_PATTERN.matcher(tier.trim()).matches()) {
         String label = tier.trim().toUpperCase(Locale.ROOT);
         if (label.startsWith("R")) {
            label = label.substring(1);
         }

         int level = label.charAt(label.length() - 1) - '0';
         if (level >= 1 && level <= 5) {
            int typeRank = label.startsWith("HT") ? 0 : (label.startsWith("LT") ? 1 : 2);
            return level * 10 + typeRank;
         } else {
            return Integer.MAX_VALUE;
         }
      } else {
         return Integer.MAX_VALUE;
      }
   }

   private static Component createTierComponent(String tier) {
      String label = tier.trim().toUpperCase(Locale.ROOT);
      if (!VALID_TIER_PATTERN.matcher(label).matches()) {
         return Component.literal(label);
      } else {
         Integer color = getTierColor(label);
         return color != null && !label.isEmpty()
            ? Component.literal(label).withStyle(style -> style.withColor(TextColor.fromRgb(color)))
            : Component.literal(label);
      }
   }

   private static Integer getTierColor(String tier) {
      if (tier == null) {
         return null;
      } else {
         String label = tier.trim().toUpperCase(Locale.ROOT);
         return label.startsWith("R") && VALID_TIER_PATTERN.matcher(label).matches() ? 4344006 : TIER_COLORS.get(label);
      }
   }

   private static String findTier(Map<String, String> tiers, String mode) {
      if (tiers == null) {
         return null;
      } else {
         for (Entry<String, String> entry : tiers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(mode)) {
               return entry.getValue();
            }
         }

         return null;
      }
   }

   private static String getIconPlaceholder(String mode) {
      String var1 = mode.toUpperCase(Locale.ROOT);

      return switch (var1) {
         case "AXEPVP" -> "\ue000";
         case "CPVP" -> "\ue001";
         case "DIAPOT" -> "\ue002";
         case "MACEPVP" -> "\ue003";
         case "SPEARMACE" -> "\ue004";
         case "NETHPOT" -> "\ue005";
         case "SMP" -> "\ue006";
         case "SPVP" -> "\ue007";
         case "UHC" -> "\ue008";
         case "DIASMP" -> "\ue009";
         case "CART" -> "\ue00a";
         default -> "";
      };
   }

   private static String modeIcon(String mode) {
      return !ZenithTierSettings.isShowGamemodeIcons() ? "" : getIconPlaceholder(mode);
   }

   @Environment(EnvType.CLIENT)
   private static final class CacheEntry {
      String username;
      Map<String, String> tiers;
      String selectedMode;
      String overall;

      CacheEntry() {
      }

      CacheEntry(String username, Map<String, String> tiers, String selectedMode, String overall) {
         this.username = username;
         this.tiers = tiers;
         this.selectedMode = selectedMode;
         this.overall = overall;
      }
   }

   @Environment(EnvType.CLIENT)
   private static final class DiskCache {
      Map<String, ZenithTierRenderer.CacheEntry> entries;
   }

   @Environment(EnvType.CLIENT)
   private static final class MentionMatch {
      final int start;
      final int end;
      final String mode;
      final String tier;
      final ZenithTierClient.PlayerTierData data;

      MentionMatch(int start, int end, String mode, String tier, ZenithTierClient.PlayerTierData data) {
         this.start = start;
         this.end = end;
         this.mode = mode;
         this.tier = tier;
         this.data = data;
      }
   }

   @Environment(EnvType.CLIENT)
   public record ServerTier(String mode, String tier) {
   }

   @Environment(EnvType.CLIENT)
   public interface ServerTierProvider {
      ZenithTierRenderer.ServerTier tierFor(UUID var1);
   }
}