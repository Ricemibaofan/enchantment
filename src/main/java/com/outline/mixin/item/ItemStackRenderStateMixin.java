package com.outline.mixin.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.outline.client.render.common.state.CurrentItemContext;
import com.outline.client.render.common.state.HeldEntityContext;
import com.outline.duck.StackHolder;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ItemStackRenderState.class})
public abstract class ItemStackRenderStateMixin implements StackHolder {
   @Shadow
   ItemDisplayContext displayContext;
   @Unique
   private ItemStack enchantment_outline$stack;
   @Unique
   private LivingEntity enchantment_outline$holder;
   @Unique
   private Vec3 enchantment_outline$origin;

   ItemStackRenderStateMixin() {
      this.enchantment_outline$stack = ItemStack.EMPTY;
   }

   public void enchantment_outline$setStack(ItemStack stack) {
      this.enchantment_outline$stack = stack;
   }

   public ItemStack enchantment_outline$getStack() {
      return this.enchantment_outline$stack;
   }

   public void enchantment_outline$setHolder(LivingEntity holder) {
      this.enchantment_outline$holder = holder;
   }

   public LivingEntity enchantment_outline$getHolder() {
      return this.enchantment_outline$holder;
   }

   public void enchantment_outline$setOrigin(@Nullable Vec3 origin) {
      this.enchantment_outline$origin = origin;
   }

   @Nullable
   public Vec3 enchantment_outline$getOrigin() {
      return this.enchantment_outline$origin;
   }

   @Inject(
      method = {"submit"},
      at = {@At("HEAD")}
   )
   private void enchantment_outline$beginSubmit(PoseStack poseStack, SubmitNodeCollector nodeCollector, int packedLight, int packedOverlay, int outlineColor, CallbackInfo ci) {
      CurrentItemContext.set(this.enchantment_outline$stack, this.displayContext);
      HeldEntityContext.push(this.enchantment_outline$holder, this.enchantment_outline$origin);
   }

   @Inject(
      method = {"submit"},
      at = {@At("RETURN")}
   )
   private void enchantment_outline$endSubmit(PoseStack poseStack, SubmitNodeCollector nodeCollector, int packedLight, int packedOverlay, int outlineColor, CallbackInfo ci) {
      CurrentItemContext.clear();
      HeldEntityContext.pop();
   }
}
