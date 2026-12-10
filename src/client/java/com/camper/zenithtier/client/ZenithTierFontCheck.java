package com.camper.zenithtier.client;

import com.camper.zenithtier.ZenithTierMod;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.Optional;
import javax.imageio.ImageIO;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

@Environment(EnvType.CLIENT)
public final class ZenithTierFontCheck {
   private static final String[] NAMES = new String[]{"axepvp", "cpvp", "diapot", "macepvp", "spearmace", "nethpot", "smp", "spvp", "uhc", "diasmp"};
   private static final int FONT_TEXTURE_LIMIT = 256;
   private static boolean done = false;

   private ZenithTierFontCheck() {
   }

   public static void runOnce(Minecraft client) {
      if (!done) {
         done = true;
         ResourceManager resources = client.getResourceManager();

         for (String name : NAMES) {
            Identifier id = Identifier.fromNamespaceAndPath("zenith-tier-mod", "textures/font/" + name + ".png");
            Optional<Resource> resource = resources.getResource(id);
            if (resource.isEmpty()) {
               ZenithTierMod.LOGGER.warn("ZenithTier font check: MISSING {}", id);
            } else {
               try (InputStream in = resource.get().open()) {
                  BufferedImage image = ImageIO.read(in);
                  if (image != null) {
                     int w = image.getWidth();
                     int h = image.getHeight();
                     if (Math.max(w, h) > 256) {
                        ZenithTierMod.LOGGER.warn("ZenithTier font check: {} is {}x{} - TOO BIG for a font glyph (limit {})", new Object[]{name, w, h, 256});
                     } else {
                        ZenithTierMod.LOGGER.info("ZenithTier font check: {} is {}x{} - ok", new Object[]{name, w, h});
                     }
                  } else {
                     ZenithTierMod.LOGGER.warn("ZenithTier font check: {} is not a readable PNG", id);
                  }
               } catch (Exception var14) {
                  ZenithTierMod.LOGGER.warn("ZenithTier font check: could not read {}: {}", id, var14.getMessage());
               }
            }
         }
      }
   }
}
