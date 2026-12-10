package com.camper.zenithtier.client.mixin;

import com.camper.zenithtier.client.ZenithTierClient;
import com.camper.zenithtier.client.ZenithTierRenderer;
import com.camper.zenithtier.client.ZenithTierSettings;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Environment(EnvType.CLIENT)
@Mixin({ChatComponent.class})
public abstract class ChatComponentMixin {
   @ModifyVariable(
      method = {"addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/GuiMessageTag;)V"},
      at = @At("HEAD"),
      argsOnly = true,
      ordinal = 0
   )
   private Component zenithTier$addTierToChat(Component message) {
      if (ZenithTierSettings.isChatEnabled() && !ZenithTierSettings.isSuppressed() && message != null && !ZenithTierRenderer.containsZenithTier(message)) {
         ClientPacketListener connection = Minecraft.getInstance().getConnection();
         if (connection == null) {
            return message;
         } else {
            String text = message.getString();
            if (text != null && !text.isEmpty()) {
               PlayerInfo bestSender = null;
               String bestUsername = null;
               int earliestIndex = Integer.MAX_VALUE;

               for (PlayerInfo playerInfo : connection.getOnlinePlayers()) {
                  String username = playerInfo.getProfile().name();
                  if (username != null && !username.isEmpty()) {
                     int idx = ZenithTierRenderer.findUsernameIndex(text, username);
                     if (idx >= 0 && idx < earliestIndex) {
                        earliestIndex = idx;
                        bestSender = playerInfo;
                        bestUsername = username;
                     }
                  }
               }

               Map<String, ZenithTierClient.PlayerTierData> mentionedPlayers = new HashMap<>();

               for (PlayerInfo playerInfox : connection.getOnlinePlayers()) {
                  String username = playerInfox.getProfile().name();
                  if (username != null && !username.isEmpty()) {
                     if (text.toLowerCase().contains(username.toLowerCase())) {
                        ZenithTierRenderer.loadPlayer(playerInfox.getProfile().id(), username);
                     }

                     if (bestUsername != null && !username.equalsIgnoreCase(bestUsername)) {
                        String lowerText = text.toLowerCase();
                        String lowerName = username.toLowerCase();
                        if (lowerText.contains("@" + lowerName) || ZenithTierRenderer.findUsernameIndex(text, username) >= 0) {
                           ZenithTierClient.PlayerTierData data = ZenithTierRenderer.getTierData(playerInfox.getProfile().id(), username);
                           if (data != null && data.tiers != null && !data.tiers.isEmpty()) {
                              mentionedPlayers.put("@" + username, data);
                              mentionedPlayers.put(username, data);
                           }
                        }
                     }
                  }
               }

               ZenithTierClient.PlayerTierData senderData = null;
               if (bestSender != null && bestUsername != null) {
                  ZenithTierRenderer.loadPlayer(bestSender.getProfile().id(), bestUsername);
                  ZenithTierClient.PlayerTierData data = ZenithTierRenderer.getTierData(bestSender.getProfile().id(), bestUsername);
                  if (data != null && data.tiers != null && !data.tiers.isEmpty()) {
                     senderData = data;
                  }
               }

               return senderData == null && mentionedPlayers.isEmpty()
                  ? message
                  : ZenithTierRenderer.formatChatMessage(senderData, message, mentionedPlayers, bestUsername);
            } else {
               return message;
            }
         }
      } else {
         return message;
      }
   }
}
