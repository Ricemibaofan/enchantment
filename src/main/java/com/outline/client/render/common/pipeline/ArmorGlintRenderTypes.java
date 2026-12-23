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
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import net.minecraft.resources.Identifier;

/**
 * 盔甲补画流光的自绘管线：形状遮罩从“深度逐位相等”换成“盔甲 layer 贴图自己的 alpha”。
 *
 * <p>原版 {@code armorEntityGlint} 的深度判据是 EQUAL——流光只在“其几何深度与本体管线写进缓冲的深度逐位相等”的
 * 像素上画。这套遮罩在原版连续绘制里成立（本体与流光同帧同矩阵）；但我们的“隐藏机制”要先把不透明本体<b>重画</b>
 * 一遍（抹掉描边内侧线，同时抹掉原版流光）、再补画流光，接缝/掠射角处两个 program 光栅化出的深度存在 ±ulp 噪声，
 * EQUAL 成片判失败 → “流光片状、断在两面交接处”，开关光影都复现（实测 2026-11-06 探针：只留补画时断口依旧）。
 * 这与 {@link OutlineGlintRenderTypes} 当年在手持物品路上踩过并解决的坑同源，配方也照抄那一条：
 * <ul>
 *   <li>遮罩：Sampler1 绑本件盔甲的 layer 贴图，用与本体 cutout 相同的阈值 0.1、相同的原始 UV discard——
 *       剪影（含描边环外侧、贴图开口）天然与本体逐像素重合，不再需要深度兼职遮罩；</li>
 *   <li>深度：LESS_OR_EQUAL + 顶点着色器里向相机方向恒定前推 1/1000 块（vsh 里 {@code z -= 0.001·w}）——
 *       等地带与 ±ulp 噪声带全部通过（接缝连续），被更近几何真实遮挡的像素（深度差 ≥ 物理重叠）仍被剪剔（不漏画）；</li>
 *   <li>其余与原版逐项对齐：Sampler0=ENCHANTED_GLINT_ARMOR、滚动=ARMOR_ENTITY_GLINT_TEXTURING、
 *       层化=VIEW_OFFSET_Z_LAYERING（与本体重画同层）、混合=GLINT、不写深度、不剔面。</li>
 * </ul>
 */
public final class ArmorGlintRenderTypes {
   private static final RenderPipeline ARMOR_GLINT_PIPELINE;
   private static final Map<Identifier, RenderType> ARMOR_GLINT;

   private ArmorGlintRenderTypes() {
   }

   /** 按“本件盔甲的 layer 贴图”各建一份（遮罩绑的就是这张贴图，四件套四种贴图，之后复用）。 */
   public static RenderType armorEntityGlint(Identifier layerTexture) {
      return ARMOR_GLINT.computeIfAbsent(layerTexture, (location) -> RenderType.create(
         "enchantment-outline_armor_glint",
         RenderSetup.builder(ARMOR_GLINT_PIPELINE)
            .withTexture("Sampler0", ItemFeatureRenderer.ENCHANTED_GLINT_ARMOR)
            .withTexture("Sampler1", location)
            .setTextureTransform(TextureTransform.ARMOR_ENTITY_GLINT_TEXTURING)
            .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
            .createRenderSetup()));
   }

   static {
      // 布局照抄 OutlineGlintRenderTypes（GLOBALS + 矩阵投影 + 双采样器），只把深度从 EQUAL 换向：
      // LESS_OR_EQUAL、不写深度。着色器是自带的 core/armor_glint 一对（遮罩 + 前推都在里面）。
      ARMOR_GLINT_PIPELINE = RenderPipeline.builder(new RenderPipeline.Snippet[]{RenderPipelines.GLOBALS_SNIPPET})
         .withLocation(Identifier.fromNamespaceAndPath("enchantment_outline", "pipeline/armor_glint"))
         .withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)
         .withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER1)
         .withVertexShader(Identifier.fromNamespaceAndPath("enchantment_outline", "core/armor_glint"))
         .withFragmentShader(Identifier.fromNamespaceAndPath("enchantment_outline", "core/armor_glint"))
         .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX)
         .withPrimitiveTopology(PrimitiveTopology.QUADS)
         .withColorTargetState(new ColorTargetState(BlendFunction.GLINT))
         .withCull(false)
         .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
         .build();
      ARMOR_GLINT = new ConcurrentHashMap<>();
   }
}
