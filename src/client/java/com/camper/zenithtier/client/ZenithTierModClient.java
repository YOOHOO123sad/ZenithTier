package com.camper.zenithtier.client;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.EndTick;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.KeyMapping.Category;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;

@Environment(EnvType.CLIENT)
public class ZenithTierModClient implements ClientModInitializer {
   private static final Category KEY_CATEGORY = Category.register(Identifier.fromNamespaceAndPath("zenith-tier-mod", "category"));
   private static final KeyMapping OPEN_SETTINGS = new KeyMapping("key.zenith-tier-mod.open_settings", -1, KEY_CATEGORY);
   private static final KeyMapping TOGGLE_TIER_DISPLAY = new KeyMapping("key.zenith-tier-mod.toggle_tier_display", -1, KEY_CATEGORY);
   private ClientPacketListener lastConnection;
   private boolean conflictWarned = false;

   public void onInitializeClient() {
      System.out.println("[ZenithTier] Client initializing...");
      ZenithTierSettings.load();
      ModConflict.scan();
      if (ModConflict.hasConflict()) {
         System.out.println("[ZenithTier] Detected conflicting mod(s): " + String.join(", ", ModConflict.getConflicts()));
      }

      KeyBindingHelper.registerKeyBinding(OPEN_SETTINGS);
      KeyBindingHelper.registerKeyBinding(TOGGLE_TIER_DISPLAY);
      ZenithTierRenderer.register();
      registerCommands();
      ClientTickEvents.END_CLIENT_TICK.register((EndTick) client -> {
         while (OPEN_SETTINGS.consumeClick()) {
            client.setScreen(new ZenithTierSettingsScreen(client.screen));
         }

         while (TOGGLE_TIER_DISPLAY.consumeClick()) {
            toggleTierDisplay(client, false);
         }

         ClientPacketListener connection = client.getConnection();
         if (connection != this.lastConnection) {
            ZenithTierRenderer.clearSession();
            this.lastConnection = connection;
         }

         LocalPlayer player = client.player;
         if (player != null) {
            ZenithTierFontCheck.runOnce(client);
            if (!this.conflictWarned && ModConflict.hasConflict()) {
               this.conflictWarned = true;
               client.gui.getChat().addMessage(
                  Component.translatable("message.zenith-tier-mod.conflict", new Object[]{String.join(", ", ModConflict.getConflicts())})
               );
            }

            ZenithTierRenderer.loadPlayer(player.getUUID(), player.getGameProfile().name());
         }
      });
      System.out.println("[ZenithTier] Client initialized!");
   }

   private static void toggleTierDisplay(Minecraft client, boolean inChat) {
      ZenithTierSettings.toggleTierDisplay();
      boolean enabled = ZenithTierSettings.isTierDisplayEnabled();
      Component message = Component.translatable(enabled ? "message.zenith-tier-mod.tier_display_on" : "message.zenith-tier-mod.tier_display_off")
         .withStyle(style -> style.withColor(TextColor.fromRgb(enabled ? 5635925 : 16733525)));
      if (inChat) {
         if (client.player != null) {
            client.player.displayClientMessage(message, false);
         }
      } else {
         client.gui.setOverlayMessage(message, false);
      }
   }

   @SuppressWarnings("unchecked")
   private static void registerCommands() {
      ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
         for (String name : new String[]{"zenithtier", "zenithtiers"}) {
            LiteralArgumentBuilder<FabricClientCommandSource> command = (LiteralArgumentBuilder<FabricClientCommandSource>) ((LiteralArgumentBuilder) ClientCommandManager.literal(name)
               .executes(context -> {
                  Minecraft client = Minecraft.getInstance();
                  client.execute(() -> toggleTierDisplay(client, true));
                  return 1;
               })).then(ClientCommandManager.argument("username", StringArgumentType.word())
                  .suggests((context, builder) -> {
                     Minecraft client = Minecraft.getInstance();
                     ClientPacketListener connection = client.getConnection();
                     List<String> playerNames = new ArrayList<>();
                     if (connection != null) {
                        for (PlayerInfo playerInfo : connection.getOnlinePlayers()) {
                           playerNames.add(playerInfo.getProfile().name());
                        }
                     }

                     return SharedSuggestionProvider.suggest(playerNames, builder);
                  })
                  .executes(context -> {
                     String username = StringArgumentType.getString(context, "username");
                     Minecraft.getInstance().execute(() -> openProfile(username));
                     return 1;
                  }));
            dispatcher.register(command);
         }
      });
   }

   public static void openProfileFromSettings(String username) {
      Minecraft.getInstance().execute(() -> openProfile(username));
   }

   private static void openProfile(String username) {
      Minecraft client = Minecraft.getInstance();
      ClientPacketListener connection = client.getConnection();
      PlayerInfo onlineInfo = null;
      if (connection != null) {
         for (PlayerInfo playerInfo : connection.getOnlinePlayers()) {
            if (playerInfo.getProfile().name().equalsIgnoreCase(username)) {
               onlineInfo = playerInfo;
               break;
            }
         }
      }

      if (onlineInfo != null) {
         GameProfile profile = onlineInfo.getProfile();
         UUID uuid = profile.id();
         client.setScreen(new ZenithTierProfileScreen(
            client.screen,
            profile,
            onlineInfo.getSkin(),
            client.getSkinManager().createLookup(profile, true),
            () -> ZenithTierClient.getPlayerTierUrgent(uuid, profile.name())
         ));
      } else {
         openNameOnlyProfile(client.screen, username);
      }
   }

   /**
    * ผู้เล่นที่ไม่อยู่ในเซิร์ฟเวอร์: หา UUID จริงจาก Mojang ก่อน เพื่อให้โหลดสกินได้
    * ถ้าไม่พบ (บัญชี offline) จึงใช้ UUID ปลอม และสกินจะเป็นค่าเริ่มต้น
    */
   private static void openNameOnlyProfile(Screen parent, String username) {
      Minecraft client = Minecraft.getInstance();
      ZenithTierClient.resolveUuidByName(username).thenAccept(resolved ->
         client.execute(() -> {
            if (resolved.isPresent()) {
               UUID uuid = resolved.get();
               GameProfile profile = new GameProfile(uuid, username);
               client.setScreen(new ZenithTierProfileScreen(
                  parent,
                  profile,
                  null,
                  client.getSkinManager().createLookup(profile, true),
                  () -> ZenithTierClient.getPlayerTierUrgent(uuid, username)
               ));
            } else {
               UUID fallback = UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
               GameProfile profile = new GameProfile(fallback, username);
               client.setScreen(new ZenithTierProfileScreen(
                  parent,
                  profile,
                  null,
                  null,
                  () -> ZenithTierClient.lookupByName(username)
               ));
            }
         })
      );
   }
}