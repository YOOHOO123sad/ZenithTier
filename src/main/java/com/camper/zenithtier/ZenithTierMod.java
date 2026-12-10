package com.camper.zenithtier;

import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ZenithTierMod implements ModInitializer {
   public static final String MOD_ID = "zenith-tier-mod";
   public static final Logger LOGGER = LoggerFactory.getLogger("zenith-tier-mod");

   public void onInitialize() {
      LOGGER.info("Hello Fabric world!");
   }

   public static Identifier id(String path) {
      return Identifier.fromNamespaceAndPath("zenith-tier-mod", path);
   }
}
