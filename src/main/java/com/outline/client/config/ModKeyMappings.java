package com.outline.client.config;

import com.mojang.blaze3d.platform.InputConstants.Type;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.KeyMapping.Category;
import net.minecraft.resources.Identifier;

public final class ModKeyMappings {
   public static final Category CATEGORY = Category.register(Identifier.fromNamespaceAndPath("enchantment_outline", "main"));
   public static final KeyMapping OPEN_CONFIG;

   private ModKeyMappings() {
   }

   static {
      OPEN_CONFIG = new KeyMapping("key.enchantment-outline.open_config", Type.KEYSYM, 296, CATEGORY);
   }
}
