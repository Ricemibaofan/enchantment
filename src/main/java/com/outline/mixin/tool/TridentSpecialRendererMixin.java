package com.outline.mixin.tool;

import com.mojang.blaze3d.vertex.PoseStack;
import com.outline.client.config.OutlineConfig;
import com.outline.client.render.common.pipeline.ArmorGlintRenderTypes;
import com.outline.client.render.common.rule.OutlineStyle;
import com.outline.client.render.common.stage.IrisCompat;
import com.outline.client.render.common.state.CurrentItemContext;
import com.outline.client.render.submit.item.DisplayItemOutlineRenderer;
import com.outline.client.render.submit.item.HeldItemOutlineRenderer;
import com.outline.client.render.submit.item.SpecialModelOutlineRenderer;
import net.minecraft.client.model.object.projectile.TridentModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState.FoilType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.special.TridentSpecialRenderer;
import net.minecraft.util.Unit;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({TridentSpecialRenderer.class})
public abstract class TridentSpecialRendererMixin {
   @Shadow
   @Final
   private TridentModel model;

   /**
    * 原版附魔开关门控：开时把 glint 形参原样传下去，让原版本体自己画 entityGlint 微光（与本模组描边环共存）；
    * 关时强制 false，只留彩色描边。
    */
   @ModifyVariable(
      method = {"submit"},
      at = @At("HEAD"),
      ordinal = 0,
      argsOnly = true
   )
   private boolean enchantment_outline$noBodyGlint(boolean glint) {
      return OutlineConfig.INSTANCE.toolGlint ? glint : false;
   }

   /**
    * 三叉戟本体的亮度门控：与盾牌/普通物品同一条满亮规则，使展示框里不再偏暗。ordinal=0 对应 submit 的首个 int 形参 packedLight。
    */
   @ModifyVariable(
      method = {"submit"},
      at = @At("HEAD"),
      ordinal = 0,
      argsOnly = true
   )
   private int enchantment_outline$fullbrightSpecial(int packedLight) {
      return OutlineStyle.boostedPackedLight(packedLight, CurrentItemContext.stack(), CurrentItemContext.context());
   }

   /**
    * 三叉戟的描边：走<b>盔甲那套晚窗口轮廓机制</b>（{@link SpecialModelOutlineRenderer}）——颜色壳排在极晚 order，紧随一次忠实复刻原版本体的
    * 不透明重绘抠掉内部、只剩最外圈贴体 rim，再补画一次 {@code entityGlint}（受 {@code toolGlint} 门控）。
    * 因为壳/本体/流光整体排在最后，手臂（order≈0 先画完）盖不到 rim → 第三人称重叠处不再消失，且本体抠内部保证干净。
    */
   @Inject(
      method = {"submit"},
      at = {@At("HEAD")}
   )
   private void enchantment_outline$specialOutline(PoseStack poseStack, SubmitNodeCollector collector, int packedLight, int packedOverlay, boolean glint, int outlineColor, CallbackInfo ci) {
      ItemStack stack = CurrentItemContext.stack();
      ItemDisplayContext context = CurrentItemContext.context();
      if (HeldItemOutlineRenderer.shouldOutline(stack, context) || DisplayItemOutlineRenderer.shouldOutline(stack, context, FoilType.NONE)) {
         // 与原版 body 绘制同亮度（满亮门控后），使晚窗口重绘的本体与原版逐像素一致。
         int light = OutlineStyle.boostedPackedLight(packedLight, stack, context);
         boolean withGlint = OutlineConfig.INSTANCE.toolGlint;
         SpecialModelOutlineRenderer.submitOutline(collector, poseStack, stack, this.model, TridentModel.TEXTURE,
             (c, posed, base) -> {
                // 本体重绘（紧随壳、抠内部）：完全复刻原版那次 submitModel。
                c.order(SpecialModelOutlineRenderer.bodySlot(base)).submitModel(this.model, Unit.INSTANCE, posed, TridentModel.TEXTURE, light, packedOverlay, outlineColor, null);
                // 附魔流光重绘（本体之后一档）：原版 glint 画在 order 1，会被晚窗口本体重绘盖掉，故补画一次。
                // 管线按光影状态二选一（同盔甲 submitArmorGlintOverBody/盾牌同款配方，2026-11-06）：开光影走原版
                // entityGlint；关光影走自绘遮罩管线——原版 EQUAL 判据在分 program 的两面交接处逐位对不上→流光片状。
                if (withGlint) {
                   c.order(base + 2).submitModel(this.model, Unit.INSTANCE, posed,
                       IrisCompat.isShaderPackInUse() ? RenderTypes.entityGlint()
                           : ArmorGlintRenderTypes.armorEntityGlint(TridentModel.TEXTURE),
                       light, packedOverlay, outlineColor, null);
                }
             });
      }
   }
}