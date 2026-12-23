package com.outline.client.render.submit.item;

import com.outline.client.render.common.rule.OutlineStyle;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * 判定世界空间展示物品（展示框、物品展示实体、掉落物）是否需要描边。它们用 {@link ItemDisplayContext#FIXED}/
 * {@link ItemDisplayContext#NONE}/{@link ItemDisplayContext#GROUND}，既非 GUI 也非手持，曾因此两者都跳过、
 * 导致框中/掉落附魔物品没有描边。环几何与提交统一走通用烘焙 quad 通道（{@link com.outline.mixin.item.SubmitNodeCollectionMixin}），
 * 不再为盾牌 / 三叉戟这类特殊模型单设第二条提交钩子。
 */
public final class DisplayItemOutlineRenderer {
   private DisplayItemOutlineRenderer() {
   }

   public static boolean isDisplayContext(ItemDisplayContext context) {
      return context == ItemDisplayContext.FIXED || context == ItemDisplayContext.NONE || context == ItemDisplayContext.GROUND;
   }

   public static boolean shouldOutline(ItemStack stack, ItemDisplayContext context, ItemStackRenderState.FoilType foilType) {
      // 附魔书豁免“带流光即描边”：foilType 非空也算流光命中，统一过 glintOutlinable 筛掉（见 OutlineStyle）。
      return OutlineStyle.gateOpen(OutlineStyle.outlineEnabledFor(stack), isDisplayContext(context), stack,
          foilType != null && foilType != ItemStackRenderState.FoilType.NONE && OutlineStyle.glintOutlinable(stack));
   }
}
