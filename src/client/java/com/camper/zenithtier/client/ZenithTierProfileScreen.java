package com.camper.zenithtier.client;

import com.camper.zenithtier.ZenithTierMod;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

@Environment(EnvType.CLIENT)
public final class ZenithTierProfileScreen extends Screen {
   private static final long REFRESH_COOLDOWN_MS = 2500L;
   private static final int LIST_WIDTH = 140;
   private static final int ROW_HEIGHT = 15;
   private static final int MIN_ROW_HEIGHT = 11;
   private static final int ICON_SIZE = 12;
   private static final int TITLE_ICON_SIZE = 10;
   private static final int SECTION_GAP = 6;
   private static final int TITLE_Y = 8;
   private static final int SKIN_TOP = 22;
   private static final int MIN_SKIN_HEIGHT = 50;
   private static final int MAX_SKIN_HEIGHT = 150;
   private static final int SKIN_LIST_GAP = 6;
   private static final int BOTTOM_MARGIN = 8;
   private static final boolean BLURRED_BACKGROUND = true;
   private static final int NAME_COLOR = -1;
   private static final int MUTED_COLOR = -7432283;
   private static final int DIVIDER_COLOR = -8355712;
   private static final int REGION_LABEL_COLOR = -11155306;
   private static final int REGION_VALUE_COLOR = -2076097;
   private static final int OVERALL_LABEL_COLOR = -8408336;
   private static final int OVERALL_VALUE_COLOR = -1486894;
   private static final int RANK_1_COLOR = -1525190;
   private static final int RANK_2_COLOR = -5656131;
   private static final int RANK_3_COLOR = -3769534;
   private static final int RANK_OTHER_COLOR = -1;
   private static final int TIP_BACKGROUND = -267386864;
   private static final int TIP_BORDER_TOP = -11919466;
   private static final int TIP_BORDER_BOTTOM = -14151588;
   private static final Map<String, Integer> TIER_POINTS = Map.ofEntries(
      Map.entry("HT1", 60),
      Map.entry("LT1", 45),
      Map.entry("HT2", 25),
      Map.entry("LT2", 16),
      Map.entry("HT3", 10),
      Map.entry("LT3", 6),
      Map.entry("HT4", 4),
      Map.entry("LT4", 3),
      Map.entry("HT5", 2),
      Map.entry("LT5", 1)
   );
   private static final int MODE_CRYSTAL = -3121934;
   private static final int MODE_SWORD = -12793626;
   private static final int MODE_UHC = -1693656;
   private static final int MODE_POT = -1027986;
   private static final int MODE_NETH_POT = -10795336;
   private static final int MODE_SMP = -11482966;
   private static final int MODE_DIA_SMP = -11542320;
   private static final int MODE_AXE = -3110350;
   private static final int MODE_MACE = -6908226;
   private static final int MODE_SPEAR_MACE = -4668202;
   private static final int TIER_UNKNOWN = -5592406;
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
   private final Screen parent;
   private final GameProfile profile;
   private final Supplier<PlayerSkin> skinLookup;
   private final Supplier<CompletableFuture<Optional<ZenithTierClient.PlayerTierData>>> dataLoader;
   private PlayerSkin skin;
   private ZenithTierClient.PlayerTierData data;
   private String status;
   private Button updateButton;
   private Button reloadButton;
   private long refreshStartedAt;
   private ZenithTierProfileScreen.DummySkinPlayer preview;
   private PlayerSkin previewSkin;
   private final Map<Identifier, Boolean> iconPresent = new HashMap<>();
   private int hoverX;
   private int hoverY;
   private final List<ZenithTierProfileScreen.HoverZone> zones = new ArrayList<>();

   public ZenithTierProfileScreen(
      Screen parent,
      GameProfile profile,
      PlayerSkin initialSkin,
      Supplier<PlayerSkin> skinLookup,
      Supplier<CompletableFuture<Optional<ZenithTierClient.PlayerTierData>>> dataLoader
   ) {
      super(Component.literal("Zenith Tier"));
      this.parent = parent;
      this.profile = profile;
      this.skin = initialSkin;
      this.skinLookup = skinLookup;
      this.dataLoader = dataLoader;
      this.status = "Loading...";
      ZenithTierClient.PlayerTierData cached = ZenithTierRenderer.getTierData(profile.id(), profile.name());
      if (cached != null) {
         this.data = cached;
         this.status = null;
      }

      this.loadData(false);
   }

   protected void init() {
      super.init();
      this.updateButton = (Button)this.addRenderableWidget(
         Button.builder(Component.literal("Update"), button -> this.loadData(true)).bounds(5, this.height - 23, 67, 18).build()
      );
      this.updateButton.setTooltip(Tooltip.create(Component.literal("Update player profile")));
      this.reloadButton = (Button)this.addRenderableWidget(
         Button.builder(Component.literal("↻"), button -> this.loadData(true)).bounds(5, this.height - 45, 20, 20).build()
      );
      this.reloadButton.setTooltip(Tooltip.create(Component.literal("Reload")));
   }

   private PlayerSkin getPreviewSkin() {
      if (this.skinLookup != null) {
         PlayerSkin lookedUp = this.skinLookup.get();
         if (lookedUp != null) {
            this.skin = lookedUp;
         }
      }

      return this.skin != null ? this.skin : DefaultPlayerSkin.get(this.profile.id());
   }

   private void loadData(boolean force) {
      if (System.currentTimeMillis() - this.refreshStartedAt >= 2500L) {
         this.refreshStartedAt = System.currentTimeMillis();
         this.status = this.data == null ? "Loading..." : "Refreshing...";
         this.setButtonsActive(false);
         if (force) {
            ZenithTierRenderer.refreshPlayer(this.profile.id(), this.profile.name());
         }

         this.dataLoader.get().thenAccept(result -> Minecraft.getInstance().execute(() -> {
            if (result.isPresent()) {
               this.data = result.get();
               this.status = null;
            } else if (this.data == null) {
               this.status = "No Zenith Tier data found";
            } else {
               this.status = "Refresh failed; showing saved data";
            }

            this.setButtonsActive(true);
         })).exceptionally(error -> {
            Minecraft.getInstance().execute(() -> {
               this.status = this.data == null ? "No Zenith Tier data found" : "Refresh failed; showing saved data";
               this.setButtonsActive(true);
            });
            return null;
         });
      }
   }

   private void setButtonsActive(boolean active) {
      if (this.updateButton != null) {
         this.updateButton.active = active;
      }

      if (this.reloadButton != null) {
         this.reloadButton.active = active;
      }
   }

   public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      super.renderBackground(graphics, mouseX, mouseY, partialTick);
   }

   public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      super.render(graphics, mouseX, mouseY, partialTick);
      this.hoverX = mouseX;
      this.hoverY = mouseY;
      this.zones.clear();
      this.drawProfile(graphics);
      this.drawHoverTooltip(graphics);
   }

   private void drawProfile(GuiGraphics g) {
      int centerX = this.width / 2;
      List<String> modes = orderedModes(this.data);
      String region = this.data != null && this.data.region != null && !this.data.region.isBlank() ? this.data.region.trim() : null;
      int infoRows = this.data == null ? 0 : (region != null ? 2 : 1);
      int rowCount = infoRows + modes.size();
      int gap = infoRows > 0 && !modes.isEmpty() ? 6 : 0;
      int reserved = 86 + gap;
      int rowHeight = rowCount == 0 ? 15 : Math.max(11, Math.min(15, (this.height - reserved) / rowCount));
      int listHeight = rowCount == 0 ? 12 : rowCount * rowHeight + gap;
      int skinHeight = Math.max(50, Math.min(150, this.height - 22 - 6 - listHeight - 8));
      int listTop = 22 + skinHeight + 6;
      this.drawTitle(g, centerX);
      this.drawSkin(g, centerX, skinHeight);
      int left = centerX - 70;
      int right = centerX + 70;
      if (rowCount == 0) {
         String message = this.status != null ? this.status : "No Zenith Tier data found";
         g.drawString(this.font, Component.literal(message), centerX - this.font.width(message) / 2, listTop, -7432283, true);
      } else {
         int y = listTop;
         if (region != null) {
            this.drawRow(g, left, right, listTop, rowHeight, null, "region.png", "Region", -11155306, region.toUpperCase(), -2076097, null);
            y = listTop + rowHeight;
         }

         if (this.data != null) {
            this.drawRow(g, left, right, y, rowHeight, null, "overall.png", "Overall", -8408336, this.overallText(), this.rankColor(), this.overallTooltip());
            y += rowHeight;
         }

         y += gap;

         for (String mode : modes) {
            String tier = findTier(this.data == null ? null : this.data.tiers, mode);
            String shown = tier != null && !tier.isBlank() ? tier.trim().toUpperCase() : "-";
            this.drawRow(g, left, right, y, rowHeight, mode, null, modeLabel(mode), getModeColor(mode), shown, tierColor(tier), this.tierTooltip(mode, tier));
            y += rowHeight;
         }
      }
   }

   private void drawTitle(GuiGraphics g, int centerX) {
      String name = this.profile.name();
      String mode = this.data == null ? null : ZenithTierRenderer.getDisplayMode(this.data, this.profile.id());
      String tier = mode == null ? null : findTier(this.data.tiers, mode);
      if (mode != null && tier != null && !tier.isBlank()) {
         String tierLabel = tier.trim().toUpperCase();
         String divider = " | ";
         boolean hasIcon = iconTextureForMode(mode) != null;
         int iconWidth = hasIcon ? 13 : 0;
         int total = iconWidth + this.font.width(tierLabel) + this.font.width(divider) + this.font.width(name);
         int x = centerX - total / 2;
         if (hasIcon) {
            this.drawModeIcon(g, mode, x, 7, 10);
            x += iconWidth;
         }

         g.drawString(this.font, Component.literal(tierLabel), x, 8, tierColor(tier), true);
         x += this.font.width(tierLabel);
         g.drawString(this.font, Component.literal(divider), x, 8, -8355712, true);
         x += this.font.width(divider);
         g.drawString(this.font, Component.literal(name), x, 8, -1, true);
      } else {
         g.drawString(this.font, Component.literal(name), centerX - this.font.width(name) / 2, 8, -1, true);
      }
   }

   private void drawSkin(GuiGraphics g, int centerX, int skinHeight) {
      ClientLevel level = Minecraft.getInstance().level;
      if (level != null) {
         PlayerSkin currentSkin = this.getPreviewSkin();
         if (this.preview == null || !currentSkin.equals(this.previewSkin)) {
            this.preview = new ZenithTierProfileScreen.DummySkinPlayer(level, this.profile, currentSkin);
            this.previewSkin = currentSkin;
         }

         int boxW = (int)(skinHeight * 0.8F);
         int x1 = centerX - boxW / 2;
         int y1 = 22;
         int x2 = x1 + boxW;
         int y2 = 22 + skinHeight;
         int scale = Math.max(10, (int)(skinHeight * 0.4F));
         float lookX = centerX;
         float lookY = y1 + skinHeight / 3.0F;
         InventoryScreen.renderEntityInInventoryFollowsMouse(g, x1, y1, x2, y2, scale, 0.0625F, lookX, lookY, this.preview);
      }
   }

   private void drawRow(
      GuiGraphics g,
      int left,
      int right,
      int y,
      int rowHeight,
      String mode,
      String iconFile,
      String label,
      int labelColor,
      String value,
      int valueColor,
      List<ZenithTierProfileScreen.TipLine> tooltip
   ) {
      int textY = y + (rowHeight - 9) / 2 + 1;
      int iconY = y + (rowHeight - 12) / 2;
      if (mode != null) {
         this.drawModeIcon(g, mode, left, iconY, 12);
      } else if (iconFile != null) {
         this.drawFileIcon(g, iconFile, left, iconY, 12);
      }

      if (tooltip != null && !tooltip.isEmpty()) {
         int hoverLeft = right - this.font.width(value) - 3;
         this.zones.add(new ZenithTierProfileScreen.HoverZone(hoverLeft, y, right + 3, y + rowHeight, tooltip));
      }

      g.drawString(this.font, Component.literal(label), left + 12 + 5, textY, labelColor, true);
      g.drawString(this.font, Component.literal(value), right - this.font.width(value), textY, valueColor, true);
   }

   private void drawModeIcon(GuiGraphics g, String mode, int x, int y, int size) {
      Identifier icon = iconTextureForMode(mode);
      if (icon != null) {
         if (this.iconExists(icon)) {
            g.blit(RenderPipelines.GUI_TEXTURED, icon, x, y, 0.0F, 0.0F, size, size, size, size);
         } else {
            g.fill(x, y, x + size, y + size, getModeColor(mode) & 16777215 | 1610612736);
         }
      }
   }

   private void drawFileIcon(GuiGraphics g, String file, int x, int y, int size) {
      Identifier icon = Identifier.fromNamespaceAndPath("zenith-tier-mod", "textures/icon/" + file);
      if (this.iconExists(icon)) {
         g.blit(RenderPipelines.GUI_TEXTURED, icon, x, y, 0.0F, 0.0F, size, size, size, size);
      }
   }

   private boolean iconExists(Identifier id) {
      return this.iconPresent.computeIfAbsent(id, key -> {
         boolean present = Minecraft.getInstance().getResourceManager().getResource(key).isPresent();
         if (!present) {
            ZenithTierMod.LOGGER.warn("Zenith Tier icon texture not found: {}", key);
         }

         return present;
      });
   }

   private static Identifier iconTextureForMode(String mode) {
      if (mode == null) {
         return null;
      } else {
         String var2 = mode.toUpperCase();

         String texture = switch (var2) {
            case "MACEPVP" -> "macepvp.png";
            case "CPVP" -> "cpvp.png";
            case "SPVP" -> "spvp.png";
            case "AXEPVP" -> "axepvp.png";
            case "UHC" -> "uhc.png";
            case "SPEARMACE" -> "spearmace.png";
            case "SMP" -> "smp.png";
            case "DIASMP" -> "diasmp.png";
            case "DIAPOT" -> "diapot.png";
            case "NETHPOT" -> "nethpot.png";
            case "CART" -> "cart.png";
            default -> null;
         };
         return texture == null ? null : Identifier.fromNamespaceAndPath("zenith-tier-mod", "textures/icon/" + texture);
      }
   }

   private String overallText() {
      if (this.data != null && this.data.overall != null && !this.data.overall.isBlank()) {
         String value = this.data.overall.trim();
         return value.startsWith("#") ? value : "#" + value;
      } else {
         return "#-";
      }
   }

   private int rankColor() {
      if (this.data != null && this.data.overall != null) {
         String digits = this.data.overall.trim().replace("#", "");

         try {
            return switch (Integer.parseInt(digits)) {
               case 1 -> -1525190;
               case 2 -> -5656131;
               case 3 -> -3769534;
               default -> -1;
            };
         } catch (NumberFormatException var3) {
            return -1;
         }
      } else {
         return -1;
      }
   }

   private static int pointsForTier(String tier) {
      if (tier == null) {
         return 0;
      } else {
         String label = tier.trim().toUpperCase();
         if (label.matches("R(?:HT|LT)[1-5]")) {
            label = label.substring(1);
         }

         Integer points = TIER_POINTS.get(label);
         return points == null ? 0 : points;
      }
   }

   private int modePoints(String mode, String tier) {
      if (this.data != null && this.data.modePoints != null && mode != null) {
         Integer fromApi = this.data.modePoints.get(mode.toUpperCase());
         if (fromApi != null) {
            return fromApi;
         }
      }

      return pointsForTier(tier);
   }

   private int totalPoints() {
      if (this.data == null) {
         return 0;
      } else if (this.data.points != null) {
         return this.data.points;
      } else {
         int total = 0;
         if (this.data.tiers != null) {
            for (Entry<String, String> entry : this.data.tiers.entrySet()) {
               total += this.modePoints(entry.getKey(), entry.getValue());
            }
         }

         return total;
      }
   }

   private static String tierTitle(String tier, String mode) {
      if (tier != null && !tier.isBlank()) {
         String value = tier.trim().toUpperCase();
         if (value.matches("R(?:HT|LT)[1-5]")) {
            return "Retired " + value.substring(1) + " " + modeLabel(mode);
         } else {
            if (value.length() == 3 && Character.isDigit(value.charAt(2))) {
               if (value.startsWith("HT")) {
                  return "High Tier " + value.charAt(2);
               }

               if (value.startsWith("LT")) {
                  return "Low Tier " + value.charAt(2);
               }
            }

            return value;
         }
      } else {
         return "";
      }
   }

   private List<ZenithTierProfileScreen.TipLine> overallTooltip() {
      if (this.data == null) {
         return null;
      } else {
         int color = this.rankColor();
         List<ZenithTierProfileScreen.TipLine> lines = new ArrayList<>();
         if (this.data.rankTitle != null && !this.data.rankTitle.isBlank()) {
            lines.add(new ZenithTierProfileScreen.TipLine(this.data.rankTitle, color));
            lines.add(new ZenithTierProfileScreen.TipLine("", color));
         }

         lines.add(new ZenithTierProfileScreen.TipLine("Points: " + this.totalPoints(), color));
         if (this.data.overall != null && !this.data.overall.isBlank()) {
            lines.add(new ZenithTierProfileScreen.TipLine("Rank: " + this.overallText(), color));
         }

         return lines;
      }
   }

   private List<ZenithTierProfileScreen.TipLine> tierTooltip(String mode, String tier) {
      if (tier != null && !tier.isBlank()) {
         int color = tierColor(tier);
         List<ZenithTierProfileScreen.TipLine> lines = new ArrayList<>();
         lines.add(new ZenithTierProfileScreen.TipLine(tierTitle(tier, mode), color));
         lines.add(new ZenithTierProfileScreen.TipLine("", color));
         lines.add(new ZenithTierProfileScreen.TipLine("Points: " + this.modePoints(mode, tier), color));
         String attained = this.data != null && this.data.attained != null && mode != null ? this.data.attained.get(mode.toUpperCase()) : null;
         lines.add(new ZenithTierProfileScreen.TipLine(
            "Attained: " + (attained != null && !attained.isBlank() ? attained : "date not provided"),
            color
         ));

         return lines;
      } else {
         return null;
      }
   }

   private void drawHoverTooltip(GuiGraphics g) {
      ZenithTierProfileScreen.HoverZone hovered = null;

      for (ZenithTierProfileScreen.HoverZone zone : this.zones) {
         if (this.hoverX >= zone.x1() && this.hoverX < zone.x2() && this.hoverY >= zone.y1() && this.hoverY < zone.y2()) {
            hovered = zone;
            break;
         }
      }

      if (hovered != null) {
         List<ZenithTierProfileScreen.TipLine> lines = hovered.lines();
         int lineHeight = 9 + 1;
         int textWidth = 0;

         for (ZenithTierProfileScreen.TipLine line : lines) {
            textWidth = Math.max(textWidth, this.font.width(line.text()));
         }

         int textHeight = lines.size() * lineHeight;
         int x = this.hoverX + 12;
         int y = this.hoverY - 12;
         if (x + textWidth + 8 > this.width) {
            x = this.hoverX - 12 - textWidth;
         }

         if (y + textHeight + 8 > this.height) {
            y = this.height - textHeight - 8;
         }

         if (y < 6) {
            y = 6;
         }

         if (x < 4) {
            x = 4;
         }

         g.fill(x - 4, y - 4, x + textWidth + 4, y + textHeight + 3, -267386864);
         g.fill(x - 4, y - 4, x + textWidth + 4, y - 3, -11919466);
         g.fill(x - 4, y + textHeight + 2, x + textWidth + 4, y + textHeight + 3, -14151588);
         g.fillGradient(x - 4, y - 3, x - 3, y + textHeight + 2, -11919466, -14151588);
         g.fillGradient(x + textWidth + 3, y - 3, x + textWidth + 4, y + textHeight + 2, -11919466, -14151588);

         for (int i = 0; i < lines.size(); i++) {
            ZenithTierProfileScreen.TipLine line = lines.get(i);
            if (!line.text().isEmpty()) {
               g.drawString(this.font, Component.literal(line.text()), x, y + i * lineHeight, line.color(), true);
            }
         }
      }
   }

   private static List<String> orderedModes(ZenithTierClient.PlayerTierData playerData) {
      if (playerData != null && playerData.tiers != null) {
         List<String> modes = new ArrayList<>();
         String[] preferredOrder = new String[]{"CPVP", "SPVP", "UHC", "CART", "DIAPOT", "NETHPOT", "SMP", "DIASMP", "AXEPVP", "MACEPVP", "SPEARMACE"};

         for (String preferred : preferredOrder) {
            String actual = findModeKey(playerData.tiers, preferred);
            if (actual != null) {
               modes.add(actual);
            }
         }

         List<String> remaining = new ArrayList<>(playerData.tiers.keySet());
         remaining.removeIf(mode -> mode == null || mode.equalsIgnoreCase("overall") || modes.stream().anyMatch(existing -> existing.equalsIgnoreCase(mode)));
         remaining.sort(Comparator.comparing(mode -> mode.toUpperCase()));
         modes.addAll(remaining);
         return modes;
      } else {
         return List.of();
      }
   }

   private static String findModeKey(Map<String, String> tiers, String requestedMode) {
      if (tiers != null && requestedMode != null) {
         for (String key : tiers.keySet()) {
            if (key != null && key.equalsIgnoreCase(requestedMode)) {
               return key;
            }
         }

         return null;
      } else {
         return null;
      }
   }

   private static String findTier(Map<String, String> tiers, String mode) {
      if (tiers != null && mode != null) {
         for (Entry<String, String> entry : tiers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(mode)) {
               return entry.getValue();
            }
         }

         return null;
      } else {
         return null;
      }
   }

   private static String modeLabel(String mode) {
      return mode == null ? "" : ZenithTierRenderer.modeDisplayName(mode);
   }

   private static int getModeColor(String mode) {
      if (mode == null) {
         return -7432283;
      } else {
         String var1 = mode.toUpperCase();

         return switch (var1) {
            case "CPVP" -> -3121934;
            case "SPVP" -> -12793626;
            case "UHC" -> -1693656;
            case "DIAPOT" -> -1027986;
            case "NETHPOT" -> -10795336;
            case "SMP" -> -11482966;
            case "DIASMP" -> -11542320;
            case "AXEPVP" -> -3110350;
            case "MACEPVP" -> -6908226;
            case "SPEARMACE" -> -4668202;
            case "CART" -> -7432283;
            default -> -7432283;
         };
      }
   }

   private static int tierColor(String tier) {
      if (tier != null && !tier.isBlank()) {
         String label = tier.trim().toUpperCase();
         if (label.matches("R(?:HT|LT)[1-5]")) {
            return -12433210;
         } else {
            Integer rgb = TIER_COLORS.get(label);
            return rgb == null ? -5592406 : 0xFF000000 | rgb;
         }
      } else {
         return -5592406;
      }
   }

   public boolean keyPressed(KeyEvent event) {
      if (event.key() == 82) {
         this.loadData(true);
         return true;
      } else if (event.key() == 256) {
         this.onClose();
         return true;
      } else {
         return super.keyPressed(event);
      }
   }

   public void onClose() {
      Minecraft.getInstance().setScreen(this.parent);
   }

   public boolean isPauseScreen() {
      return false;
   }

   @Environment(EnvType.CLIENT)
   private static final class DummySkinPlayer extends AbstractClientPlayer {
      private final PlayerSkin previewSkin;

      private DummySkinPlayer(ClientLevel level, GameProfile profile, PlayerSkin previewSkin) {
         super(level, profile);
         this.setId(Integer.MAX_VALUE);
         this.setPos(0.0, 0.0, 0.0);
         this.previewSkin = previewSkin != null ? previewSkin : DefaultPlayerSkin.get(profile.id());
      }

      public PlayerSkin getSkin() {
         return this.previewSkin;
      }
   }

   @Environment(EnvType.CLIENT)
   private record HoverZone(int x1, int y1, int x2, int y2, List<ZenithTierProfileScreen.TipLine> lines) {
   }

   @Environment(EnvType.CLIENT)
   private record TipLine(String text, int color) {
   }
}
