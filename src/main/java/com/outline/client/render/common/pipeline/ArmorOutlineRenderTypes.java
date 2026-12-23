package com.outline.client.render.common.pipeline;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.outline.client.render.common.stage.IrisCompat;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

public final class ArmorOutlineRenderTypes {
   private static final RenderPipeline ENTITY_OUTLINE_PIPELINE;
   private static final RenderPipeline ENTITY_OUTLINE_DEPTH_PIPELINE;
   private static final Map<Identifier, RenderType> ENTITY_OUTLINE;
   private static final Map<Identifier, RenderType> ENTITY_OUTLINE_DEPTH;

   private ArmorOutlineRenderTypes() {
   }

   private static RenderPipeline.Snippet outlineSnippet() {
      return RenderPipeline.builder(new RenderPipeline.Snippet[]{RenderPipelines.MATRICES_FOG_SNIPPET})
          .withVertexShader(Identifier.fromNamespaceAndPath("enchantment_outline", "core/armor_outline"))
          .withFragmentShader(Identifier.fromNamespaceAndPath("enchantment_outline", "core/armor_outline"))
          .withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER2)
          .withVertexBinding(0, DefaultVertexFormat.ENTITY)
          .withPrimitiveTopology(PrimitiveTopology.QUADS)
          .buildSnippet();
   }

   public static RenderType armorOutline(Identifier texture) {
      return (RenderType)ENTITY_OUTLINE.computeIfAbsent(texture, (location) -> RenderType.create("enchantment-outline_armor_outline", RenderSetup.builder(ENTITY_OUTLINE_PIPELINE).withTexture("Sampler0", location).useLightmap().createRenderSetup()));
   }

   public static RenderType armorOutlineDepth(Identifier texture) {
      return (RenderType)ENTITY_OUTLINE_DEPTH.computeIfAbsent(texture, (location) -> RenderType.create("enchantment-outline_armor_outline_depth", RenderSetup.builder(ENTITY_OUTLINE_DEPTH_PIPELINE).withTexture("Sampler0", location).useLightmap().createRenderSetup()));
   }

   static {
      ENTITY_OUTLINE_PIPELINE = RenderPipeline.builder(new RenderPipeline.Snippet[]{outlineSnippet()}).withLocation(Identifier.fromNamespaceAndPath("enchantment_outline", "pipeline/armor_outline")).withCull(false).withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, 15)).withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false)).withShaderDefine("ALPHA_CUTOUT", 0.1F).build();
      ENTITY_OUTLINE_DEPTH_PIPELINE = RenderPipeline.builder(new RenderPipeline.Snippet[]{outlineSnippet()}).withLocation(Identifier.fromNamespaceAndPath("enchantment_outline", "pipeline/armor_outline_depth")).withCull(false).withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, 0)).withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true)).withShaderDefine("ALPHA_CUTOUT", 0.1F).build();
      ENTITY_OUTLINE = new ConcurrentHashMap<>();
      ENTITY_OUTLINE_DEPTH = new ConcurrentHashMap<>();
      IrisCompat.assignPipeline(ENTITY_OUTLINE_PIPELINE, "ENTITIES_CUTOUT");
      IrisCompat.assignPipeline(ENTITY_OUTLINE_DEPTH_PIPELINE, "ENTITIES_CUTOUT");
   }
}