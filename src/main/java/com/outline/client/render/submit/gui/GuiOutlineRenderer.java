package com.outline.client.render.submit.gui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.outline.client.render.common.stage.IrisCompat;
import com.outline.client.render.common.color.OutlineColor;
import com.outline.client.render.common.color.OutlineColor.Feature;
import com.outline.client.geometry.common.OutlineGeometry;
import com.outline.client.render.common.pipeline.GuiOutlineRenderTypes;
import com.outline.client.render.common.rule.OutlineStyle;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** 为 GUI 上下文中的物品图标描边，厚度/颜色用图标组专属设置。图标带流光时微光叠在描边环上，本体不显示。 */
public final class GuiOutlineRenderer {
   // 把放大的模型描边画在图标“之后”：平面 position_colour 管线不看深度、严格按提交顺序绘制，
   // 因此用很靠前的 order（与叠穿盔甲同一惯例）让放大的形状只露出一圈细剪影，不会盖住物品。
   public static final int GUI_OUTLINE_ORDER = -9124657;

   private GuiOutlineRenderer() {
   }

   public static boolean shouldOutlineGui(ItemStack stack, ItemDisplayContext context, ItemStackRenderState.FoilType foilType) {
      // 附魔书豁免“带流光即描边”（图标里书的流光常驻，见 OutlineStyle#glintOutlinable）。
      return OutlineStyle.gateOpen(OutlineStyle.guiEnabledFor(stack), context == ItemDisplayContext.GUI, stack,
          foilType != null && foilType != ItemStackRenderState.FoilType.NONE && OutlineStyle.glintOutlinable(stack));
   }

   public static boolean shouldOutlineGuiModel(ItemStack stack, ItemDisplayContext context, boolean glint) {
      if (!OutlineStyle.guiEnabledFor(stack)
          || context != ItemDisplayContext.GUI
          || IrisCompat.isShadowPass()
          || stack.isEmpty()) {
         return false;
      } else {
         return (glint && OutlineStyle.glintOutlinable(stack)) || OutlineStyle.whitelisted(stack);
      }
   }

   public static <S> void submitGuiModelOutline(SubmitNodeCollector collector, PoseStack poseStack, ItemStack stack,
                                                Model<? super S> model, S state) {
      int color = OutlineColor.colorAt(Feature.GUI, stack);
      float scale = 1.0F + OutlineColor.thicknessPixels(Feature.GUI, stack) * 0.06F;
      PoseStack scaled = new PoseStack();
      scaled.last().pose().set(poseStack.last().pose());
      scaled.last().normal().set(poseStack.last().normal());
      scaled.scale(scale, scale, scale);
      RenderType flat = GuiOutlineRenderTypes.guiModelOutline(OutlineGeometry.WHITE_TEXTURE);
      collector.order(GUI_OUTLINE_ORDER).submitModel(model, state, scaled, flat, OutlineStyle.FULLBRIGHT_LIGHT, OverlayTexture.NO_OVERLAY, color, null, 0, null);
      if (OutlineStyle.glintEnabledFor(stack) && OutlineStyle.glinted(stack)) {
         collector.order(GUI_OUTLINE_ORDER).submitModel(model, state, scaled, RenderTypes.entityGlint(), OutlineStyle.FULLBRIGHT_LIGHT, OverlayTexture.NO_OVERLAY, -1, null, 0, null);
      }
   }
}
