package com.outline.mixin.item;

import com.outline.client.render.common.state.CurrentItemContext;
import net.minecraft.client.renderer.ItemInHandRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(
   value = {ItemInHandRenderer.class},
   priority = 500
)
public abstract class ItemInHandRendererMixin {
   @Inject(
      method = {"submitHandsWithItems"},
      at = {@At("HEAD")}
   )
   private void enchantment_outline$beginHandPhase(CallbackInfo ci) {
      CurrentItemContext.setHandPhase(true);
   }

   @Inject(
      method = {"submitHandsWithItems"},
      at = {@At("RETURN")}
   )
   private void enchantment_outline$endHandPhase(CallbackInfo ci) {
      CurrentItemContext.setHandPhase(false);
   }
}
