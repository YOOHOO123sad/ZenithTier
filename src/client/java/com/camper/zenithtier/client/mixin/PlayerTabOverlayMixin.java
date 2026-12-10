package com.camper.zenithtier.client.mixin;

import com.camper.zenithtier.client.ZenithTierClient;
import com.camper.zenithtier.client.ZenithTierRenderer;
import com.camper.zenithtier.client.ZenithTierSettings;
import java.util.List;
import java.util.UUID;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Environment(EnvType.CLIENT)
@Mixin({PlayerTabOverlay.class})
public abstract class PlayerTabOverlayMixin {
   @Invoker("getPlayerInfos")
   public abstract List<PlayerInfo> zenithTier$getPlayerInfos();

   @Inject(
      method = {"getNameForDisplay"},
      at = {@At("RETURN")},
      cancellable = true
   )
   private void zenithTier$addTierToTab(PlayerInfo playerInfo, CallbackInfoReturnable<Component> cir) {
      if (ZenithTierSettings.isPlayerListEnabled() && !ZenithTierSettings.isSuppressed()) {
         UUID uuid = playerInfo.getProfile().id();
         String name = playerInfo.getProfile().name();
         ZenithTierRenderer.loadPlayer(uuid, name);
         ZenithTierClient.PlayerTierData data = ZenithTierRenderer.getTierData(uuid, name);
         if (data != null && data.tiers != null && !data.tiers.isEmpty()) {
            Component current = (Component)cir.getReturnValue();
            if (!ZenithTierRenderer.containsZenithTier(current)) {
               cir.setReturnValue(ZenithTierRenderer.createSelectedNametag(data, current, uuid, 1));
            }
         }
      }
   }

   @Inject(
      method = {"render"},
      at = {@At("RETURN")}
   )
   private void zenithTier$renderTierTooltip(GuiGraphics guiGraphics, int scaledWidth, Scoreboard scoreboard, Objective objective, CallbackInfo ci) {
      if (ZenithTierSettings.isPlayerListEnabled() && !ZenithTierSettings.isSuppressed()) {
         Minecraft minecraft = Minecraft.getInstance();
         if (minecraft.level != null && minecraft.player != null) {
            List<PlayerInfo> players = this.zenithTier$getPlayerInfos();
            if (players != null && !players.isEmpty()) {
               int playerCount = players.size();
               int rowsPerColumn = playerCount;

               int columns;
               for (columns = 1; rowsPerColumn > 20; rowsPerColumn = (playerCount + columns - 1) / columns) {
                  columns++;
               }

               boolean showLatencyColumn = minecraft.getConnection() != null && minecraft.getConnection().getConnection().isEncrypted();
               int scoreWidth = objective != null ? 90 : 0;
               Font font = minecraft.font;
               int maxNameWidth = 0;

               for (PlayerInfo player : players) {
                  Component name = player.getTabListDisplayName();
                  if (name == null) {
                     name = Component.literal(player.getProfile().name());
                  }

                  maxNameWidth = Math.max(maxNameWidth, font.width(name));
               }

               int slotBase = (showLatencyColumn ? 9 : 0) + maxNameWidth + scoreWidth + 13;
               int slotWidth = Math.min(slotBase * columns, scaledWidth - 50) / columns;
               int totalWidth = slotWidth * columns + (columns - 1) * 5;
               int startX = scaledWidth / 2 - totalWidth / 2;
               int mouseX = (int)minecraft.mouseHandler.xpos();
               int mouseY = (int)minecraft.mouseHandler.ypos();
               int relativeX = mouseX - startX;
               if (relativeX >= 0) {
                  int column = relativeX / (slotWidth + 5);
                  if (column >= 0 && column < columns) {
                     int row = (mouseY - 10) / 9;
                     if (row >= 0 && row < rowsPerColumn) {
                        int index = column * rowsPerColumn + row;
                        if (index >= 0 && index < playerCount) {
                           PlayerInfo hovered = players.get(index);
                           UUID uuid = hovered.getProfile().id();
                           String name = hovered.getProfile().name();
                           ZenithTierRenderer.loadPlayer(uuid, name);
                           ZenithTierClient.PlayerTierData data = ZenithTierRenderer.getTierData(uuid, name);
                           if (data != null && data.tiers != null && !data.tiers.isEmpty()) {
                              List<Component> lines = ZenithTierRenderer.buildTierTooltipLines(data);
                              if (!lines.isEmpty()) {
                                 int lineHeight = 9 + 2;
                                 int tooltipWidth = 0;

                                 for (Component line : lines) {
                                    tooltipWidth = Math.max(tooltipWidth, font.width(line));
                                 }

                                 int pad = 4;
                                 int boxX = mouseX + 8;
                                 int boxY = mouseY + 8;
                                 int boxW = tooltipWidth + pad * 2;
                                 int boxH = lines.size() * lineHeight + pad * 2;
                                 guiGraphics.fill(boxX - pad, boxY - pad, boxX + boxW, boxY + boxH, -1072689136);
                                 guiGraphics.fill(boxX - pad, boxY - pad, boxX + boxW, boxY - pad + 1, -13421773);
                                 guiGraphics.fill(boxX - pad, boxY + boxH - 1, boxX + boxW, boxY + boxH, -13421773);

                                 for (int i = 0; i < lines.size(); i++) {
                                    guiGraphics.drawString(font, lines.get(i), boxX, boxY + i * lineHeight, 16777215);
                                 }
                              }
                           }
                        }
                     }
                  }
               }
            }
         }
      }
   }
}
