package com.outline.client.render.common.pipeline;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.outline.client.render.common.stage.ScreenCopyStage;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

/**
 * 开光影链尾「本体重绘」的屏幕拷贝管线：几何、矩阵、深度语义与旧的满亮重绘完全一致（同一批本体 quad、
 * 同一份 {@code 0.02} 朝相机偏置、GEQUAL 判据），唯一区别是像素来源——fragment 直接取回
 * {@link ScreenCopyStage} 在画环前拷贝的那一帧（光影后链的合成结果），不再采样贴图、不再吃光照。
 *
 * <p>混合必须<b>关闭</b>（无 BlendFunction、colorMask 全开）：这一笔的职责是逐像素原样覆盖环填进剪影的
 * 内沿，半透明混合会把刚画好的环色混回本体里，等于把描边内沿糊掉。
 *
 * <p>遮罩（Sampler1 = 物品自己那张图集，与 {@code OutlineGlintRenderTypes} 同一做法）不可省：剑这类斜向
 * 物品的环就活在 quad 矩形内的透明像素上，旧配方靠原版 cutout 重绘的 discard 让它们幸存；拷贝若不
 * discard 整片矩形盖回去，环会被啾成残缺。
 *
 * <p>与 {@code hull()} 同理<b>不登记给 Iris</b>：链尾在整条光影链之后，登记只会得到
 * {@code Missing program} 的 WARN 且毫无收益（S5 的教训）。
 */
public final class BodyScreenCopyRenderTypes {
   private static final RenderPipeline BODY_COPY_PIPELINE;
   private static final Map<Identifier, RenderType> BODY_COPY;

   private BodyScreenCopyRenderTypes() {
   }

   /** 遮罩要采物品自己那张图集，故按图集各建一份（物品/方块图集最多两张，之后复用）。 */
   public static RenderType bodyCopy(Identifier atlas) {
      return BODY_COPY.computeIfAbsent(atlas, (location) -> RenderType.create(
          "enchantment-outline_body_screen_copy",
          RenderSetup.builder(BODY_COPY_PIPELINE)
              .withTexture("Sampler0", ScreenCopyStage.TEXTURE_ID)
              .withTexture("Sampler1", location)
              .createRenderSetup()));
   }

   static {
      BODY_COPY_PIPELINE = RenderPipeline.builder(new RenderPipeline.Snippet[]{RenderPipelines.GLOBALS_SNIPPET})
          .withLocation(Identifier.fromNamespaceAndPath("enchantment_outline", "pipeline/body_screen_copy"))
          .withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)
          .withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER1)
          .withVertexShader(Identifier.fromNamespaceAndPath("enchantment_outline", "core/screen_copy"))
          .withFragmentShader(Identifier.fromNamespaceAndPath("enchantment_outline", "core/screen_copy"))
          .withVertexBinding(0, DefaultVertexFormat.ENTITY)
          .withPrimitiveTopology(PrimitiveTopology.QUADS)
          .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, 0xF))
          .withCull(false)
          .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
          .build();
      BODY_COPY = new ConcurrentHashMap<>();
   }
}
