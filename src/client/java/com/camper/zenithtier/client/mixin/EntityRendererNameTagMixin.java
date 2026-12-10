package com.camper.zenithtier.client.mixin;

import com.camper.zenithtier.client.ZenithTierClient;
import com.camper.zenithtier.client.ZenithTierRenderer;
import com.camper.zenithtier.client.ZenithTierSettings;
import java.util.Locale;
import java.util.UUID;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Display.TextDisplay;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Environment(EnvType.CLIENT)
@Mixin({EntityRenderer.class})
public abstract class EntityRendererNameTagMixin {
   @Inject(
      method = {"extractRenderState(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/entity/state/EntityRenderState;F)V"},
      at = {@At("TAIL")},
      require = 1
   )
   private void zenithTier$addTierToNameTag(Entity entity, EntityRenderState state, float partialTick, CallbackInfo ci) {
      if (entity instanceof AbstractClientPlayer player) {
         String name = player.getGameProfile().name();
         if (hasAttachedNameDisplay(player, name)) {
            state.nameTag = null;
            return;
         }

         Component current = state.nameTag;
         if (ZenithTierSettings.isNametagEnabled() && !ZenithTierSettings.isSuppressed()) {
            if (current != null && !ZenithTierRenderer.containsZenithTier(current)) {
               UUID uuid = player.getUUID();
               ZenithTierRenderer.loadPlayer(uuid, name);
               ZenithTierClient.PlayerTierData data = ZenithTierRenderer.getTierData(uuid, name);
               if (data != null && data.tiers != null && !data.tiers.isEmpty()) {
                  state.nameTag = ZenithTierRenderer.createSelectedModNametag(data, current, uuid);
               }
            }
         }
      }
   }

   private static boolean hasAttachedNameDisplay(AbstractClientPlayer player, String username) {
      if (username == null || username.isEmpty()) {
         return false;
      }

      String normalizedUsername = username.toLowerCase(Locale.ROOT);
      for (Entity passenger : player.getPassengers()) {
         if (passenger instanceof TextDisplay textDisplay) {
            String text = textDisplay.getText().getString();
            String normalizedText = text.toLowerCase(Locale.ROOT);
            int index = normalizedText.indexOf(normalizedUsername);
            while (index >= 0) {
               int end = index + normalizedUsername.length();
               boolean startsToken = index == 0 || !isNameCharacter(normalizedText.charAt(index - 1));
               boolean endsToken = end == normalizedText.length() || !isNameCharacter(normalizedText.charAt(end));
               if (startsToken && endsToken) {
                  return true;
               }

               index = normalizedText.indexOf(normalizedUsername, index + 1);
            }
         }
      }

      return false;
   }

   private static boolean isNameCharacter(char character) {
      return character >= 'A' && character <= 'Z'
         || character >= 'a' && character <= 'z'
         || character >= '0' && character <= '9'
         || character == '_';
   }
}
