package com.outline.mixin.tool;

import com.mojang.blaze3d.vertex.PoseStack;
import com.outline.client.geometry.common.OutlineHull;
import com.outline.client.geometry.common.OutlineHullBuilder;
import com.outline.client.render.common.OutlineSubmitDispatcher;
import com.outline.client.render.common.color.OutlineColor;
import com.outline.client.render.common.color.OutlineColor.Feature;
import com.outline.client.render.submit.item.HeldItemOutlineRenderer;
import com.outline.duck.ThrownTridentHolder;
import java.util.List;
import net.minecraft.client.model.object.projectile.TridentModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ThrownTridentRenderer;
import net.minecraft.client.renderer.entity.state.ThrownTridentRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 投掷出去的三叉戟也描边：它的模型由实体渲染通道直接提交（不走 {@code submitItem}，也不走物品渲染状态），
 * 所以捕获点搬到这里，几何仍然从 {@link TridentModel} 的真实立方体面抽，与手持三叉戟、与工具完全同一条通道。
 *
 * <p>两段都覆盖：判定写在 {@code extractRenderState}（那里还握着实体），每帧都跑，于是飞行途中与插在方块 /
 * 实体上那一段都会命中——原版对这两段走的是同一个渲染器与同一份渲染状态。
 */
@Mixin({ThrownTridentRenderer.class})
public abstract class ThrownTridentRendererMixin {
   @Shadow
   @Final
   private TridentModel model;

   /**
    * 采集期判定：把普通手持物品那一条规则（开关放行 + 带流光或白名单，{@code self} 显示模式只看本地玩家自己投的）
    * 跑一遍，命中就把武器堆叠挂到渲染状态上，未命中挂 {@code null} —— 提交期不必再读实体，也不必重复判。
    */
   @Inject(
      method = {"extractRenderState(Lnet/minecraft/world/entity/projectile/arrow/ThrownTrident;Lnet/minecraft/client/renderer/entity/state/ThrownTridentRenderState;F)V"},
      at = {@At("TAIL")}
   )
   private void enchantment_outline$cacheWeaponItem(ThrownTrident trident, ThrownTridentRenderState state, float tickDelta, CallbackInfo ci) {
      ItemStack stack = trident.getWeaponItem();
      ((ThrownTridentHolder)(Object)state).enchantment_outline$setWeaponItem(
          HeldItemOutlineRenderer.shouldOutlineThrown(stack, trident.getOwner()) ? stack : null);
   }

   /**
    * 提交期描边：注入在<b>本体那次</b> {@code submitModel} 之前，那份 {@code PoseStack} 已经含投掷物的世界平移与
    * {@code yRot - 90} / {@code xRot + 90} 两次旋转（{@code submit} 自己 push 的那个姿态里），因此环与本体同参考系；
    * 只匹配带 {@code Identifier} 的那次调用（流光那次带 {@code RenderType}），一帧一次捕获。
    *
    * <p>厚度只取滑杆值：展示缩放补偿是给物品 {@code ItemTransform} 用的，这条通道上没有它。落表与排序交给
    * {@link OutlineSubmitDispatcher#onThrownSubmit}（提交期状态是残值，世界坐标当场传）。
    */
   @Inject(
      method = {"submit(Lnet/minecraft/client/renderer/entity/state/ThrownTridentRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V"},
      at = {@At(
         value = "INVOKE",
         target = "Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/resources/Identifier;IIILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V",
         shift = At.Shift.BEFORE
      )}
   )
   private void enchantment_outline$thrownOutline(ThrownTridentRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
      ItemStack stack = ((ThrownTridentHolder)(Object)state).enchantment_outline$getWeaponItem();
      if (stack != null) {
         List<OutlineHull> hulls = OutlineHullBuilder.buildFromModel(this.model, TridentModel.TEXTURE, OutlineColor.thicknessPixels(Feature.HELD, stack));
         OutlineSubmitDispatcher.onThrownSubmit(stack, poseStack, hulls, new Vec3(state.x, state.y, state.z), state.lightCoords, OverlayTexture.NO_OVERLAY);
      }
   }
}
