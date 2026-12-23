package com.outline.client.render.submit.item;

import com.outline.client.config.OutlineConfig;
import com.outline.client.render.common.state.CurrentItemContext;
import com.outline.client.render.common.state.GuiPreviewContext;
import com.outline.client.render.common.state.HeldEntityContext;
import com.outline.client.render.common.stage.IrisCompat;
import com.outline.client.render.common.rule.OutlineStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** 手持物品的“要不要描边”判定（只判规则，不产生几何）。盾牌 / 三叉戟这类特殊模型的几何由几何层
 * 直接从模型抽（{@code OutlineHullBuilder#buildFromModel}），在本模组的提交钩子那侧现取。 */
public final class HeldItemOutlineRenderer {
   private HeldItemOutlineRenderer() {
   }

   public static boolean shouldOutline(ItemStack stack, ItemDisplayContext context) {
      if (IrisCompat.isShadowPass()) {
         return false;
      } else if (GuiPreviewContext.isActive()) {
         return false;
      } else if (OutlineStyle.isHeldContext(context) && !stack.isEmpty()) {
         if (isForeignCopyOfOwnItem(context)) {
            return false;
         } else if ("self".equals(OutlineConfig.INSTANCE.displayMode) && !HeldEntityContext.isLocalPlayer()) {
            return false;
         } else if (OutlineStyle.isGeneral(stack)) {
            return OutlineConfig.INSTANCE.generalEnabled && OutlineStyle.whitelisted(stack);
         } else {
            // 与 GUI 图标规则一致：任何带流光物品（附魔、金苹果这类常亮流光、被覆写流光的）即使不在白名单也描边
            // （附魔书豁免，见 {@link OutlineStyle#glintOutlinable}）；白名单额外覆盖无附魔工具。手持盔甲遵循盔甲开关而非工具开关。
            return OutlineStyle.outlineEnabledFor(stack)
                && (OutlineStyle.whitelisted(stack) || OutlineStyle.glintOutlinable(stack));
         }
      } else {
         return false;
      }
   }

   private static boolean isForeignCopyOfOwnItem(ItemDisplayContext context) {
      if (!context.firstPerson() && !CurrentItemContext.handPhase()) {
         return !HeldEntityContext.isStrictlyLocalPlayer() ? false : Minecraft.getInstance().options.getCameraType().isFirstPerson();
      } else {
         return false;
      }
   }

   /**
    * 投掷出去的三叉戟：它不走物品渲染状态通道（由 {@code ThrownTridentRenderer} 直接提交模型），准入规则却与普通
    * 手持物品同一条——开关放行，且“带附魔流光或已在白名单”；{@code self} 显示模式下只描本地玩家自己投出的那支。
    *
    * @param owner 投出这支三叉戟的实体（{@code Projectile#getOwner()} 可为 null：发射者已离场、或直接用刷怪蛋生成）
    */
   public static boolean shouldOutlineThrown(ItemStack stack, @Nullable Entity owner) {
      if (IrisCompat.isShadowPass() || GuiPreviewContext.isActive() || stack.isEmpty()) {
         return false;
      } else if (!OutlineStyle.outlineEnabledFor(stack)) {
         return false;
      } else if (!OutlineStyle.glintOutlinable(stack) && !OutlineStyle.whitelisted(stack)) {
         return false;
      } else {
         return !"self".equals(OutlineConfig.INSTANCE.displayMode) || owner == Minecraft.getInstance().player;
      }
   }
}
