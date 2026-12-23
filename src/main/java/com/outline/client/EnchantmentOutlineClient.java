package com.outline.client;

import com.outline.client.config.ModKeyMappings;
import com.outline.client.geometry.armor.ArmorModelThickener;
import com.outline.client.geometry.armor.ArmorTextureAlpha;
import com.outline.client.geometry.common.OutlineHullBuilder;
import com.outline.client.geometry.common.OutlineSilhouette;
import com.outline.client.render.common.rule.OutlineStyle;
import com.outline.client.config.OutlineConfigScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;

public final class EnchantmentOutlineClient implements ClientModInitializer {
   public void onInitializeClient() {
      KeyMappingHelper.registerKeyMapping(ModKeyMappings.OPEN_CONFIG);
      ClientTickEvents.END_CLIENT_TICK.register(EnchantmentOutlineClient::onClientTick);
      registerCacheInvalidation();
   }

   private static void registerCacheInvalidation() {
      ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
         public Identifier getFabricId() {
            return Identifier.fromNamespaceAndPath("enchantment_outline", "outline_caches");
         }

         public void onResourceManagerReload(ResourceManager manager) {
            OutlineSilhouette.clearCache();
            OutlineHullBuilder.clearCache();
            ArmorTextureAlpha.clearCache();
            ArmorModelThickener.clearCache();
            OutlineStyle.clearItemIdCache();
         }
      });
   }

   private static void onClientTick(Minecraft minecraft) {
      while(ModKeyMappings.OPEN_CONFIG.consumeClick()) {
         if (minecraft.gui.screen() == null) {
            OutlineConfigScreen.open();
         }
      }

   }
}
