package com.camper.zenithtier.client;

import com.camper.zenithtier.ZenithTierMod;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;

@Environment(EnvType.CLIENT)
public final class ZenithTierSettings {
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
   private static final String FILE_NAME = "zenith-tier-mod.json";
   private static boolean tierDisplayEnabled = true;
   private static boolean nametagEnabled = true;
   private static boolean playerListEnabled = false;
   private static boolean chatEnabled = false;
   private static boolean ownTierHudEnabled = true;
   private static boolean disableOnConflict = false;
   private static String selectedMode = "AUTO";
   private static boolean showRetired = true;
   private static boolean showGamemodeIcons = true;
   private static String highestTierMode = "ALWAYS";

   private ZenithTierSettings() {
   }

   public static boolean isTierDisplayEnabled() {
      return tierDisplayEnabled;
   }

   public static void toggleTierDisplay() {
      tierDisplayEnabled = !tierDisplayEnabled;
      save();
   }

   public static boolean isNametagEnabled() {
      return tierDisplayEnabled && nametagEnabled;
   }

   public static boolean isPlayerListEnabled() {
      return tierDisplayEnabled && playerListEnabled;
   }

   public static boolean isChatEnabled() {
      return tierDisplayEnabled && chatEnabled;
   }

   public static boolean isOwnTierHudEnabled() {
      return ownTierHudEnabled;
   }

   public static boolean isDisableOnConflict() {
      return disableOnConflict;
   }

   public static String getSelectedMode() {
      return selectedMode;
   }

   public static void setSelectedMode(String mode) {
      selectedMode = mode != null && !mode.isBlank() ? mode.toUpperCase() : "AUTO";
      save();
      Minecraft client = Minecraft.getInstance();
      if (client.player != null) {
         String username = client.player.getGameProfile().name();
         UUID uuid = ZenithTierRenderer.getTierUuid(client.player);
         String apiMode = "AUTO".equalsIgnoreCase(selectedMode) ? null : selectedMode;
         ZenithTierRenderer.updateSelectedMode(uuid, username, apiMode);
         ZenithTierClient.setSelectedMode(uuid, apiMode);
      }
   }

   public static boolean isSuppressed() {
      return disableOnConflict && ModConflict.hasConflict();
   }

   public static boolean isShowRetired() {
      return showRetired;
   }

   public static void setShowRetired(boolean enabled) {
      showRetired = enabled;
      save();
   }

   public static boolean isShowGamemodeIcons() {
      return showGamemodeIcons;
   }

   public static void setShowGamemodeIcons(boolean enabled) {
      showGamemodeIcons = enabled;
      save();
   }

   public static String getHighestTierMode() {
      return highestTierMode;
   }

   public static void cycleHighestTierMode() {
      String var0 = highestTierMode;

      highestTierMode = switch (var0) {
         case "ALWAYS" -> "SELECTED";
         case "SELECTED" -> "OFF";
         default -> "ALWAYS";
      };
      save();
   }

   public static void setNametagEnabled(boolean enabled) {
      nametagEnabled = enabled;
      save();
   }

   public static void setPlayerListEnabled(boolean enabled) {
      playerListEnabled = enabled;
      save();
   }

   public static void setChatEnabled(boolean enabled) {
      chatEnabled = enabled;
      save();
   }

   public static void setOwnTierHudEnabled(boolean enabled) {
      ownTierHudEnabled = enabled;
      save();
   }

   public static void setDisableOnConflict(boolean enabled) {
      disableOnConflict = enabled;
      save();
   }

   public static void load() {
      Path path = getPath();
      if (Files.exists(path)) {
         try {
            ZenithTierSettings.SettingsFile settings = (ZenithTierSettings.SettingsFile)GSON.fromJson(
               Files.readString(path), ZenithTierSettings.SettingsFile.class
            );
            if (settings != null) {
               if (settings.tierDisplayEnabled != null) {
                  tierDisplayEnabled = settings.tierDisplayEnabled;
               }

               nametagEnabled = settings.nametagEnabled != null ? settings.nametagEnabled : tierDisplayEnabled;
               playerListEnabled = settings.playerListEnabled != null && settings.playerListEnabled;
               chatEnabled = settings.chatEnabled != null && settings.chatEnabled;
               ownTierHudEnabled = settings.ownTierHudEnabled != null ? settings.ownTierHudEnabled : true;
               disableOnConflict = settings.disableOnConflict != null && settings.disableOnConflict;
               selectedMode = settings.selectedMode != null && !settings.selectedMode.isBlank() ? settings.selectedMode.toUpperCase() : "AUTO";
               showRetired = settings.showRetired != null ? settings.showRetired : true;
               showGamemodeIcons = settings.showGamemodeIcons != null ? settings.showGamemodeIcons : true;
               highestTierMode = settings.highestTierMode != null ? settings.highestTierMode : "ALWAYS";
            }
         } catch (Exception var2) {
            ZenithTierMod.LOGGER.warn("Could not load client settings", var2);
         }
      }
   }

   private static void save() {
      try {
         Files.createDirectories(getPath().getParent());
         Files.writeString(
            getPath(),
            GSON.toJson(
               new ZenithTierSettings.SettingsFile(
                  tierDisplayEnabled,
                  nametagEnabled,
                  playerListEnabled,
                  chatEnabled,
                  ownTierHudEnabled,
                  disableOnConflict,
                  selectedMode,
                  showRetired,
                  showGamemodeIcons,
                  highestTierMode
               )
            )
         );
      } catch (IOException var1) {
         ZenithTierMod.LOGGER.warn("Could not save client settings", var1);
      }
   }

   private static Path getPath() {
      return Path.of("config", "zenith-tier-mod.json");
   }

   @Environment(EnvType.CLIENT)
   private record SettingsFile(
      Boolean tierDisplayEnabled,
      Boolean nametagEnabled,
      Boolean playerListEnabled,
      Boolean chatEnabled,
      Boolean ownTierHudEnabled,
      Boolean disableOnConflict,
      String selectedMode,
      Boolean showRetired,
      Boolean showGamemodeIcons,
      String highestTierMode
   ) {
   }
}
