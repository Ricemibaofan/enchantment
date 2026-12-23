package com.outline.mixin.item;

import com.outline.duck.StackHolder;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ItemModelResolver.class})
public abstract class ItemModelResolverMixin {
   @Inject(
      method = {"updateForTopItem"},
      at = {@At("HEAD")}
   )
   private void enchantment_outline$stashStack(ItemStackRenderState renderState, ItemStack stack, ItemDisplayContext displayContext, @Nullable Level level, @Nullable ItemOwner owner, int seed, CallbackInfo ci) {
      ((StackHolder)renderState).enchantment_outline$setStack(stack);
      ((StackHolder)renderState).enchantment_outline$setHolder(owner == null ? null : owner.asLivingEntity());
      // 展示框 / 掉落的 owner 不是 LivingEntity（asLivingEntity() 为 null），但都实现 ItemOwner，有世界坐标。
      // 提交期的 PoseStack 平移恒为 0，重放的画家排序只能靠这个坐标，否则排序会退化成提交顺序。
      ((StackHolder)renderState).enchantment_outline$setOrigin(owner == null ? null : owner.position());
   }
}
