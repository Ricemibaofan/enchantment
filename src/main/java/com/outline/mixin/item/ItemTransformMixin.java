package com.outline.mixin.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.outline.client.render.common.state.DisplayScale;
import net.minecraft.client.resources.model.cuboid.ItemTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ItemTransform.class})
public abstract class ItemTransformMixin {
   @Inject(
      method = {"apply"},
      at = {@At("HEAD")}
   )
   private void enchantment_outline$captureScale(boolean leftHand, PoseStack.Pose pose, CallbackInfo ci) {
      DisplayScale.set(((ItemTransform)(Object)this).scale());
   }
}
