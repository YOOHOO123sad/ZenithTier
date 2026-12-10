package com.camper.zenithtier.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

@Environment(EnvType.CLIENT)
public final class ZenithTierSettingsScreen extends Screen {
   private static final int BTN_W = 220;
   private static final int BTN_H = 20;
   private static final int GAP = 24;
   private final Screen parent;
   private EditBox searchBox;
   private Button enabledBtn;
   private Button gamemodeBtn;
   private Button retiredBtn;
   private Button highestBtn;
   private Button iconsBtn;
   private Button playerListBtn;

   public ZenithTierSettingsScreen(Screen parent) {
      super(Component.literal("Zenith Tier Settings"));
      this.parent = parent;
   }

   protected void init() {
      int x = this.width / 2 - 110;
      int y = Math.max(30, this.height / 2 - 130);
      this.enabledBtn = (Button)this.addRenderableWidget(Button.builder(Component.empty(), b -> {
         ZenithTierSettings.toggleTierDisplay();
         this.refresh();
      }).bounds(x, y, 220, 20).build());
      y += 24;
      this.gamemodeBtn = (Button)this.addRenderableWidget(Button.builder(Component.empty(), b -> {
         this.cycleSelectedMode();
         this.refresh();
      }).bounds(x, y, 220, 20).build());
      y += 24;
      this.retiredBtn = (Button)this.addRenderableWidget(Button.builder(Component.empty(), b -> {
         ZenithTierSettings.setShowRetired(!ZenithTierSettings.isShowRetired());
         this.refresh();
      }).bounds(x, y, 220, 20).build());
      y += 24;
      this.highestBtn = (Button)this.addRenderableWidget(Button.builder(Component.empty(), b -> {
         ZenithTierSettings.cycleHighestTierMode();
         this.refresh();
      }).bounds(x, y, 220, 20).build());
      y += 24;
      this.iconsBtn = (Button)this.addRenderableWidget(Button.builder(Component.empty(), b -> {
         ZenithTierSettings.setShowGamemodeIcons(!ZenithTierSettings.isShowGamemodeIcons());
         this.refresh();
      }).bounds(x, y, 220, 20).build());
      y += 24;
      this.playerListBtn = (Button)this.addRenderableWidget(Button.builder(Component.empty(), b -> {
         ZenithTierSettings.setPlayerListEnabled(!ZenithTierSettings.isPlayerListEnabled());
         this.refresh();
      }).bounds(x, y, 220, 20).build());
      y += 24;
      this.addRenderableWidget(Button.builder(Component.literal("Clear Tiers Cache"), b -> ZenithTierRenderer.clearCache()).bounds(x, y, 220, 20).build());
      y += 24;
      this.searchBox = (EditBox)this.addRenderableWidget(new EditBox(this.font, x, y, 140, 20, Component.literal("Player")));
      this.searchBox.setHint(Component.literal("Player name"));
      this.addRenderableWidget(Button.builder(Component.literal("Search"), b -> {
         String name = this.searchBox.getValue().trim();
         if (!name.isEmpty()) {
            ZenithTierModClient.openProfileFromSettings(name);
         }
      }).bounds(x + 146, y, 74, 20).build());
      y += 34;
      this.addRenderableWidget(Button.builder(Component.literal("Reset To Default"), b -> {
         ZenithTierSettings.setNametagEnabled(true);
         ZenithTierSettings.setPlayerListEnabled(false);
         ZenithTierSettings.setChatEnabled(false);
         ZenithTierSettings.setShowRetired(true);
         ZenithTierSettings.setShowGamemodeIcons(true);
         ZenithTierSettings.setSelectedMode("AUTO");
         this.refresh();
      }).bounds(this.width / 2 - 110, y, 108, 20).build());
      this.addRenderableWidget(Button.builder(Component.literal("Done"), b -> this.onClose()).bounds(this.width / 2 + 2, y, 108, 20).build());
      this.refresh();
   }

   private static Component toggle(String label, boolean on) {
      return Component.literal(label + ": ")
         .append(on ? Component.literal("ON").withStyle(ChatFormatting.GREEN) : Component.literal("OFF").withStyle(ChatFormatting.RED));
   }

   private void refresh() {
      this.enabledBtn.setMessage(toggle("Enabled", ZenithTierSettings.isTierDisplayEnabled()));
      String mode = ZenithTierSettings.getSelectedMode();
      this.gamemodeBtn
         .setMessage(
            Component.literal("Gamemode: ")
               .append(
                  Component.literal(mode.equals("AUTO") ? "None" : ZenithTierRenderer.modeDisplayName(mode))
                     .withStyle(mode.equals("AUTO") ? ChatFormatting.GRAY : ChatFormatting.RED)
               )
         );
      this.retiredBtn.setMessage(toggle("Show Retired", ZenithTierSettings.isShowRetired()));
      this.highestBtn.setMessage(Component.literal("Show Highest Tier: " + ZenithTierSettings.getHighestTierMode()));
      this.iconsBtn.setMessage(toggle("Show Gamemode Icons", ZenithTierSettings.isShowGamemodeIcons()));
      this.playerListBtn.setMessage(toggle("Show Tiers in Player List", ZenithTierSettings.isPlayerListEnabled()));
   }

   private void cycleSelectedMode() {
      List<String> modes = new ArrayList<>();
      modes.add("AUTO");
      LocalPlayer player = Minecraft.getInstance().player;
      if (player != null) {
         ZenithTierClient.PlayerTierData data = ZenithTierRenderer.getTierData(player.getUUID());
         if (data != null && data.tiers != null && !data.tiers.isEmpty()) {
            List<String> owned = new ArrayList<>(data.tiers.keySet());
            owned.sort(Comparator.comparing(String::toUpperCase));
            modes.addAll(owned);
         }
      }

      String current = ZenithTierSettings.getSelectedMode();
      int next = 0;

      for (int i = 0; i < modes.size(); i++) {
         if (modes.get(i).equalsIgnoreCase(current)) {
            next = (i + 1) % modes.size();
            break;
         }
      }

      ZenithTierSettings.setSelectedMode(modes.get(next));
   }

   public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      super.render(graphics, mouseX, mouseY, partialTick);
      graphics.drawCenteredString(this.font, this.title, this.width / 2, Math.max(15, this.height / 2 - 150), -1);
   }

   public void onClose() {
      Minecraft.getInstance().setScreen(this.parent);
   }
}
