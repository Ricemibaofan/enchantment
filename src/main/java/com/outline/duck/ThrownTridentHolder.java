package com.outline.duck;

import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * duck 接口：把「该不该描边」所需的那份武器堆叠挂到投掷物的渲染状态上。
 *
 * <p>渲染状态只带 {@code isFoil} 这种布尔信号，而描边准入还要读附魔与白名单；{@code extractRenderState} 是唯一
 * 还握着实体（{@code ThrownTrident}）的时机，故在那里把堆叠抄一份下来，提交期只读它。
 */
public interface ThrownTridentHolder {
   /** 命中描边判定时存该武器堆叠，否则存 {@code null}（提交期据此决定要不要抽几何）。 */
   void enchantment_outline$setWeaponItem(@Nullable ItemStack stack);

   @Nullable
   ItemStack enchantment_outline$getWeaponItem();
}
