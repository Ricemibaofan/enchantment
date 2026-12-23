package com.outline.client.render.common.pipeline;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.outline.client.render.common.stage.IrisCompat;
import java.util.Optional;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

/**
 * 物品描边环的三条自绘管线：世界/展示框链尾重放用的 {@code hull()}、开光影链前（第一人称手 + 自己
 * 第二 / 三人称手持）内联写进 G-buffer 的 {@code shaderHand()}，以及只往深度打记号的 {@code handDepthMark()}。
 */
public final class OutlineHullRenderTypes {
   private static final RenderPipeline HULL_PIPELINE;
   private static final RenderPipeline HULL_TONED_PIPELINE;
   private static final RenderPipeline SHADER_HAND_PIPELINE;
   private static final RenderPipeline HAND_DEPTH_MARK_PIPELINE;
   private static final RenderType HULL;
   private static final RenderType HULL_TONED;
   private static final RenderType SHADER_HAND;
   private static final RenderType HAND_DEPTH_MARK;

   private OutlineHullRenderTypes() {
   }

   /**
    * 环的常规通道：半透明混合、测深度不写深度（写深度会让本体重绘抠不穿环，见 BUGS.md B3）。
    *
    * <p>已实测否决“给环抢深度”：多边形偏置从 1.0/10 一路加到 10/50，环本身毫无变化（不变粗、不穿墙），
    * 只会泄到后面画的流光层把 EQUAL 测试搞崩 → 环不是深度比较的输家，别再往这个方向试。
    */
   public static RenderType hull() {
      return HULL;
   }

   /**
    * 开光影链尾专用环：几何 / 混合 / 深度与 {@link #hull()} 逐位相同，只把像素来路换成自定义
    * {@code core/hull_ring}，在链尾对环色补一段等效 tonemap（线性化 + ACES + 反变换），让第三人称 / 展示框 /
    * 掉落环的屏幕值≈第一人称经后链的值。不登记给 Iris（链尾在整条光影链之后，登记只会得 Missing program WARN）。
    */
   public static RenderType hullToned() {
      return HULL_TONED;
   }

   /**
    * 开光影 · <b>链前</b>那两格（第一人称手、自己第二 / 三人称手持）的环：<b>当场写进 G-buffer</b> 的环管线。
    *
    * <p>与 {@link #hull()} 的矩阵/混合/深度语义完全相同（GEQUAL、不写深度），差别只有一件：它被登记给 Iris 的
    * {@code BASIC_COLOR}，于是这份几何由光影包的 {@code gbuffers_basic} 着色。这一步是整条对接的枢纽 ——
    * 手部通道画环时<b>本体的深度就在深度缓冲里</b>，逐面环的背面条带、压在剪影内的内沿会被深度测试自然剔掉，
    * 于是线条宽度与关光影逐像素同语义（这正是旧「链尾重放 + 恒可见」方案把线条画粗一倍的根因：链尾的深度缓冲
    * 是世界的，手根本没写进去，只能放开深度判据）。
    *
    * <p>进 G-buffer 之后，环的颜色由光影包的「描边直通」决定：{@code gbuffers_basic} 在本 program 的材质槽写保留
    * 号 200，{@code d4_deferred_shading} 据此认出这一笔是描边、原色直出，不吃延迟光照。第一人称在这条路上观感
    * 正确；第三人称仍不对（同一份环几何在世界像素上得到另一种结果），逐条排查见 {@code BUGS.md} B10。
    *
    * <p>已实测否决「把颜色从着色链里摘出来」这一类做法（2026-11-05 记录层实验，见 {@code BUGS.md} B10）：让
    * {@code gbuffers_basic} 定稿颜色、由 {@code c1} 在链尾整像素替换，第一人称会立刻退化成和第三人称一样的糊块。
    * 因为第一人称那条细线好看靠的不是着色，而是<b>后画的手部本体把环的内半个带宽盖掉了</b>；链尾替换读到的
    * 是链前那趟留下的记录，于是把本该被本体盖住的内沿又涂回环色。改描边的颜色路径之前，必须先回答
    * 「内半个带宽由谁盖掉」这个问题。
    *
    * <p>顶点色必须全不透明：本包 {@code fixup_translucent()} 会把 {@code alpha < 0.9} 压成 {@code ×0.25}。
    */
   public static RenderType shaderHand() {
      return SHADER_HAND;
   }

   /**
    * 开光影 · 链前两格专用的<b>深度记号</b>环：与 {@link #shaderHand()} 同一套几何、同一套当时 live 的矩阵，
    * 但<strong>只写深度、不写颜色</strong>（颜色写出掩码为 0）。
    *
    * <p>环本体必须保持不写深度（{@link #shaderHand()}：写了深度，紧随的本体重绘就抠不掉内半个带宽，描边当场
    * 退化成实心片，见 BUGS.md B3），于是环带那些像素在主深度缓冲里留下的仍是<b>身后世界</b>的深度 —— 链尾的
    * 展示框重绘因此在这些像素通过测试、把手环啃掉。本层补写的就是「环本来该有的那个深度」，细节见
    * {@code HandDepthMark}。
    *
    * <p>深度测试用 {@code GREATER_THAN_OR_EQUAL} 而不是 {@code ALWAYS}：手上那些像素总有可能真的被更近的世界
    * 几何盖住（那些像素的环在手部那一趟就被剔了，本就没画出来），用 {@code ALWAYS}
    * 会把更远的深度写进缓冲 → 链尾那批重绘的遮挡判断全乱（“轮廓穿墙”）。与
    * {@code ArmorOutlineRenderTypes#armorOutlineDepth} 里“补层必须不赢过已有近者”是同一条约束。
    *
    * <p>它<b>不</b>登记给 Iris：这一趟只要光栅化与深度写出，颜色与 G-buffer 一概不碰，走的是 vanilla
    * {@code core/position_color}，让光影包参与反而会把记号当成几何写进延迟链。代价是拿不到光影包给
    * 彩色环加的 TAA 亚像素抖动，两趟覆盖面差 ≤1px；那条“有手的深度、无 gbuffer 数据”的悬垂像素由
    * {@code d4_deferred_shading} 复位成真空天空兜底（不做这件事就是贴天空那圈黑边，见 {@code BUGS.md} B9）。
    */
   public static RenderType handDepthMark() {
      return HAND_DEPTH_MARK;
   }

   static {
      HULL_PIPELINE = RenderPipeline.builder(new RenderPipeline.Snippet[]{RenderPipelines.GLOBALS_SNIPPET})
          .withLocation(Identifier.fromNamespaceAndPath("enchantment_outline", "pipeline/hull"))
          .withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)
          .withVertexShader("core/position_color")
          .withFragmentShader("core/position_color")
          .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
          .withPrimitiveTopology(PrimitiveTopology.QUADS)
          .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
          .withCull(false)
          .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
          .build();
      HULL = RenderType.create("enchantment-outline_hull", RenderSetup.builder(HULL_PIPELINE).createRenderSetup());
      HULL_TONED_PIPELINE = RenderPipeline.builder(new RenderPipeline.Snippet[]{RenderPipelines.GLOBALS_SNIPPET})
          .withLocation(Identifier.fromNamespaceAndPath("enchantment_outline", "pipeline/hull_toned"))
          .withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)
          .withVertexShader(Identifier.fromNamespaceAndPath("enchantment_outline", "core/hull_ring"))
          .withFragmentShader(Identifier.fromNamespaceAndPath("enchantment_outline", "core/hull_ring"))
          .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
          .withPrimitiveTopology(PrimitiveTopology.QUADS)
          .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
          .withCull(false)
          .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
          .build();
      HULL_TONED = RenderType.create("enchantment-outline_hull_toned", RenderSetup.builder(HULL_TONED_PIPELINE).createRenderSetup());
      SHADER_HAND_PIPELINE = RenderPipeline.builder(new RenderPipeline.Snippet[]{RenderPipelines.GLOBALS_SNIPPET})
          .withLocation(Identifier.fromNamespaceAndPath("enchantment_outline", "pipeline/shader_hand"))
          .withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)
          .withVertexShader("core/position_color")
          .withFragmentShader("core/position_color")
          .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
          .withPrimitiveTopology(PrimitiveTopology.QUADS)
          .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
          .withCull(false)
          .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
          .build();
      SHADER_HAND = RenderType.create("enchantment-outline_shader_hand", RenderSetup.builder(SHADER_HAND_PIPELINE).createRenderSetup());
      HAND_DEPTH_MARK_PIPELINE = RenderPipeline.builder(new RenderPipeline.Snippet[]{RenderPipelines.GLOBALS_SNIPPET})
          .withLocation(Identifier.fromNamespaceAndPath("enchantment_outline", "pipeline/hand_depth_mark"))
          .withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)
          .withVertexShader("core/position_color")
          .withFragmentShader("core/position_color")
          .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
          .withPrimitiveTopology(PrimitiveTopology.QUADS)
          // 三个参数依次是混合、目标格式、颜色写出掩码；掩码 0 = RGBA 全部不写，只留深度。
          .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, 0))
          .withCull(false)
          .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
          .build();
      HAND_DEPTH_MARK = RenderType.create("enchantment-outline_hand_depth_mark", RenderSetup.builder(HAND_DEPTH_MARK_PIPELINE).createRenderSetup());
      // 登记给 Iris 的 BASIC_COLOR（静态登记表 coreShaderMap.put，装光影前调用也安全；没装 Iris 时静默 false，
      // 管线照用原版 position_color，与关光影同一条路径）。每个管线只登记一次：重复登记 Iris 直接抛 ISE，
      // 所以这里放在静态初始化里，天然只跑一次。
      IrisCompat.assignPipeline(SHADER_HAND_PIPELINE, "BASIC_COLOR");
   }
}