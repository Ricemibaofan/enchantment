package com.outline.duck;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

public interface StackHolder {
   void enchantment_outline$setStack(ItemStack stack);

   ItemStack enchantment_outline$getStack();

   void enchantment_outline$setHolder(LivingEntity entity);

   LivingEntity enchantment_outline$getHolder();

   /**
    * 物品持有者的世界坐标（展示框 / 掉落的持有者就是框实体 / 物品实体，手持是持有者实体）。
    *
    * <p>提交期拿到的 PoseStack 平移恒为 0、算不出远近，重放的画家排序只能靠这个坐标（见
    * {@code OutlineDeferred#viewDepth}）。取不到持有者时存 null。
    */
   void enchantment_outline$setOrigin(@Nullable Vec3 origin);

   @Nullable
   Vec3 enchantment_outline$getOrigin();
}
