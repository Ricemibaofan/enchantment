package com.outline.mixin.tool;

import com.outline.duck.ThrownTridentHolder;
import net.minecraft.client.renderer.entity.state.ThrownTridentRenderState;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * 给 {@link ThrownTridentRenderState} 挂上武器堆叠（duck 接口 {@link ThrownTridentHolder}），与
 * {@code ItemStackRenderStateMixin} 同一套做法：判定在 {@code extractRenderState}（那里还握着实体）做，
 * 提交期只读结果。
 */
@Mixin({ThrownTridentRenderState.class})
public abstract class ThrownTridentRenderStateMixin implements ThrownTridentHolder {
   @Unique
   @Nullable
   private ItemStack enchantment_outline$weaponItem;

   public void enchantment_outline$setWeaponItem(@Nullable ItemStack stack) {
      this.enchantment_outline$weaponItem = stack;
   }

   @Nullable
   public ItemStack enchantment_outline$getWeaponItem() {
      return this.enchantment_outline$weaponItem;
   }
}
