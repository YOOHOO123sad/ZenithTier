package com.camper.zenithtier.client.mixin;

import com.camper.zenithtier.client.ZenithTierClient;
import com.camper.zenithtier.client.ZenithTierRenderer;
import com.camper.zenithtier.client.ZenithTierSettings;
import java.util.List;
import java.util.UUID;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.Font;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.DisplayRenderer.TextDisplayRenderer;
import net.minecraft.client.renderer.entity.state.TextDisplayEntityRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Display.TextDisplay;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Environment(EnvType.CLIENT)
@Mixin(
   value = {TextDisplayRenderer.class},
   priority = 1100
)
public abstract class TextDisplaySplitTagMixin {
   @Shadow
   @Final
   private Font font;
   @Unique
   private TextDisplay zenithTier$currentTextDisplay;

   @Inject(
      method = {"extractRenderState(Lnet/minecraft/world/entity/Display$TextDisplay;Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;F)V"},
      at = {@At("HEAD")},
      require = 1
   )
   private void zenithTier$captureTextDisplay(TextDisplay entity, TextDisplayEntityRenderState state, float partialTick, CallbackInfo ci) {
      this.zenithTier$currentTextDisplay = entity;
   }

   @Inject(
      method = {"extractRenderState(Lnet/minecraft/world/entity/Display$TextDisplay;Lnet/minecraft/client/renderer/entity/state/TextDisplayEntityRenderState;F)V"},
      at = {@At("RETURN")},
      require = 1
   )
   private void zenithTier$clearTextDisplay(TextDisplay entity, TextDisplayEntityRenderState state, float partialTick, CallbackInfo ci) {
      this.zenithTier$currentTextDisplay = null;
   }

   @ModifyArgs(
      method = {"splitLines(Lnet/minecraft/network/chat/Component;I)Lnet/minecraft/world/entity/Display$TextDisplay$CachedInfo;"},
      at = @At(
         value = "INVOKE",
         target = "Lnet/minecraft/client/gui/Font;split(Lnet/minecraft/network/chat/FormattedText;I)Ljava/util/List;"
      ),
      require = 1
   )
   private void zenithTier$addPrefixAndKeepOnOneLine(Args args) {
      FormattedText formattedText = (FormattedText)args.get(0);
      if (formattedText instanceof Component original && ZenithTierSettings.isNametagEnabled() && !ZenithTierSettings.isSuppressed()) {
         TextDisplay textDisplay = this.zenithTier$currentTextDisplay;
         if (textDisplay != null) {
            Entity vehicle = textDisplay.getVehicle();
            if (vehicle instanceof AbstractClientPlayer player && player.getUUID().equals(vehicle.getUUID())) {
               String name = player.getGameProfile().name();
               UUID uuid = player.getUUID();
               ZenithTierRenderer.loadPlayer(uuid, name);
               ZenithTierClient.PlayerTierData data = ZenithTierRenderer.getTierData(uuid, name);
               if (data != null && data.tiers != null && !data.tiers.isEmpty()) {
                  String text = original.getString();
                  String targetName = data.username;
                  boolean matchesPlayerName = zenithTier$containsNameToken(text, name);
                  boolean matchesTargetName = targetName != null && !targetName.isBlank() && text.trim().equalsIgnoreCase(targetName.trim());
                  if (matchesPlayerName || matchesTargetName) {
                     Component prefix = ZenithTierRenderer.createTextBadgePrefix(data, uuid);
                     if (prefix != null) {
                        String matchingName = matchesPlayerName ? name : targetName.trim();
                        MutableComponent combined = zenithTier$copyComponentTree(original);
                        if (zenithTier$insertPrefixBeforeName(combined, matchingName, prefix)) {
                           args.set(0, combined);
                           args.set(1, Math.max((Integer)args.get(1), this.font.width(combined)));
                        }
                     }
                  }
               }
            }
         }
      }
   }

   @Unique
   private static MutableComponent zenithTier$copyComponentTree(Component source) {
      MutableComponent copy = source.copy();
      List<Component> siblings = copy.getSiblings();

      for (int index = 0; index < siblings.size(); index++) {
         siblings.set(index, zenithTier$copyComponentTree(siblings.get(index)));
      }

      return copy;
   }

   @Unique
   private static boolean zenithTier$insertPrefixBeforeName(MutableComponent component, String name, Component prefix) {
      List<Component> siblings = component.getSiblings();

      for (int index = 0; index < siblings.size(); index++) {
         Component sibling = siblings.get(index);
         if (zenithTier$containsNameToken(sibling.getString(), name)) {
            siblings.add(index, prefix);
            return true;
         }

         if (sibling instanceof MutableComponent mutableSibling && zenithTier$insertPrefixBeforeName(mutableSibling, name, prefix)) {
            return true;
         }
      }

      return false;
   }

   @Unique
   private static boolean zenithTier$containsNameToken(String text, String name) {
      if (text != null && name != null && !name.isEmpty()) {
         for (int index = 0; index <= text.length() - name.length(); index++) {
            if (text.regionMatches(true, index, name, 0, name.length())) {
               int end = index + name.length();
               boolean startsToken = index == 0 || !zenithTier$isNameCharacter(text.charAt(index - 1));
               boolean endsToken = end == text.length() || !zenithTier$isNameCharacter(text.charAt(end));
               if (startsToken && endsToken) {
                  return true;
               }
            }
         }

         return false;
      } else {
         return false;
      }
   }

   @Unique
   private static boolean zenithTier$isNameCharacter(char character) {
      return character >= 'A' && character <= 'Z' || character >= 'a' && character <= 'z' || character >= '0' && character <= '9' || character == '_';
   }
}
