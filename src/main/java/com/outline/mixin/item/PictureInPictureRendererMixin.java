package com.outline.mixin.item;

import com.outline.client.render.common.state.GuiPreviewContext;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({PictureInPictureRenderer.class})
public abstract class PictureInPictureRendererMixin {
   @Inject(
      method = {"prepare"},
      at = {@At("HEAD")}
   )
   private void enchantment_outline$beginPreview(CallbackInfo ci) {
      GuiPreviewContext.push();
   }

   @Inject(
      method = {"prepare"},
      at = {@At("RETURN")}
   )
   private void enchantment_outline$endPreview(CallbackInfo ci) {
      GuiPreviewContext.pop();
   }
}
