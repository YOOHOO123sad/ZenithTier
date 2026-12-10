package com.camper.zenithtier.client;

import java.util.LinkedHashSet;
import java.util.Set;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.loader.api.FabricLoader;

@Environment(EnvType.CLIENT)
public final class ModConflict {
   private static final Set<String> KNOWN_CONFLICTING_MODS = Set.of("mctiers", "mctier", "mctiers-fabric", "tiers", "zenithtier");
   private static final Set<String> CONFLICTS = new LinkedHashSet<>();
   private static boolean scanned = false;

   private ModConflict() {
   }

   public static void scan() {
      if (!scanned) {
         scanned = true;
         FabricLoader loader = FabricLoader.getInstance();

         for (String modId : KNOWN_CONFLICTING_MODS) {
            if (loader.isModLoaded(modId)) {
               loader.getModContainer(modId).ifPresent(container -> CONFLICTS.add(container.getMetadata().getName()));
            }
         }
      }
   }

   public static boolean hasConflict() {
      return !CONFLICTS.isEmpty();
   }

   public static Set<String> getConflicts() {
      return CONFLICTS;
   }
}
