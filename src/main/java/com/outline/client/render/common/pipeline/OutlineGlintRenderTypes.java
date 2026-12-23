package com.outline.client.render.common.pipeline;

import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import net.minecraft.resources.Identifier;

/**
 * 自绘的原版附魔流光层，只在开光影时使用。
 *
 * <p>为什么不用原版 {@link net.minecraft.client.renderer.rendertype.RenderTypes#glint()}：那条管线的深度比较是
 * EQUAL，也就是流光的形状遮罩完全建立在"流光像素的深度与本体重绘写下的深度逐位相等"上。关光影时两者走同一条
 * vanilla 变换，确实逐位相等；开光影时本体走光影的 gbuffers program（带 TAA 逐帧抖动）、流光走另一个 program
 * （无抖动），两份光栅化深度对不上，而且物品面越侧向相机（屏幕内深度梯度越大）偏差越明显 → EQUAL 整片判失败，
 * 表现为"正面有流光、掠射角整条消失"，转动时就是闪烁。任何朝相机/远离相机的偏置都救不了它（偏置只会让两边更不相等）。
 *
 * <p>本层把遮罩换成物品贴图自身的 alpha（与本体 cutout 同一阈值、同一批 UV，边缘天然重合），深度改用
 * GREATER_THAN_OR_EQUAL + 顶点着色器向相机恒定前推 1/1000 块（vsh 里 {@code z -= 0.001·w}，与
 * {@link ArmorGlintRenderTypes} 同款配方）：前推后流光面恒比本体平面近，GTOE 判据下 TAA 噪声带全过、
 * 接缝连续；真实遮挡仍因物理重叠远大于前推量而被正常剪剔。混合仍是 BlendFunction.GLINT、
 * 贴图仍是 ENCHANTED_GLINT_ITEM、滚动仍是 GLINT_TEXTURING，动画与叠加方式与原版一致。
 */
public final class OutlineGlintRenderTypes {
   private static final RenderPipeline ITEM_GLINT_PIPELINE;
   private static final Map<Identifier, RenderType> ITEM_GLINT;

   private OutlineGlintRenderTypes() {
   }

   /** 遮罩要采物品自己那张图集，故按图集各建一份（物品/方块图集最多两张，之后复用）。 */
   public static RenderType itemGlint(Identifier atlas) {
      return ITEM_GLINT.computeIfAbsent(atlas, (location) -> RenderType.create(
         "enchantment-outline_item_glint",
         RenderSetup.builder(ITEM_GLINT_PIPELINE)
            .withTexture("Sampler0", ItemFeatureRenderer.ENCHANTED_GLINT_ITEM)
            .withTexture("Sampler1", location)
            .setTextureTransform(TextureTransform.GLINT_TEXTURING)
            .createRenderSetup()));
   }

   static {
      ITEM_GLINT_PIPELINE = RenderPipeline.builder(new RenderPipeline.Snippet[]{RenderPipelines.GLOBALS_SNIPPET})
         .withLocation(Identifier.fromNamespaceAndPath("enchantment_outline", "pipeline/item_glint"))
         .withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)
         .withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER1)
         .withVertexShader(Identifier.fromNamespaceAndPath("enchantment_outline", "core/item_glint"))
         .withFragmentShader(Identifier.fromNamespaceAndPath("enchantment_outline", "core/item_glint"))
         .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX)
         .withPrimitiveTopology(PrimitiveTopology.QUADS)
         .withColorTargetState(new ColorTargetState(BlendFunction.GLINT))
         .withCull(false)
         .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
         .build();
      ITEM_GLINT = new ConcurrentHashMap<>();
   }
}