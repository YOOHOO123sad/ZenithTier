package com.camper.zenithtier.client.mixin;

import com.camper.zenithtier.client.ZenithTierClient;
import com.camper.zenithtier.client.ZenithTierRenderer;
import com.camper.zenithtier.client.ZenithTierSettings;
import java.util.UUID;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Environment(EnvType.CLIENT)
@Mixin({Player.class})
public abstract class PlayerDisplayNameMixin {
   @Inject(
      method = {"getDisplayName"},
      at = {@At("RETURN")},
      cancellable = true
   )
   private void zenithTier$addTierToDisplayName(CallbackInfoReturnable<Component> cir) {
      Player self = (Player)(Object)this;
      if (self instanceof AbstractClientPlayer) {
         if (ZenithTierSettings.isNametagEnabled() && !ZenithTierSettings.isSuppressed()) {
            Component current = (Component)cir.getReturnValue();
            if (current != null && !ZenithTierRenderer.containsZenithTier(current)) {
               UUID uuid = self.getUUID();
               String name = self.getGameProfile().name();
               ZenithTierRenderer.loadPlayer(uuid, name);
               ZenithTierClient.PlayerTierData data = ZenithTierRenderer.getTierData(uuid, name);
               if (data != null && data.tiers != null && !data.tiers.isEmpty()) {
                  cir.setReturnValue(ZenithTierRenderer.createSelectedNametag(data, current, uuid, 1));
               }
            }
         }
      }
   }
}
