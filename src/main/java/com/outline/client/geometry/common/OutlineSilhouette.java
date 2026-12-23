package com.outline.client.geometry.common;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.renderer.texture.SpriteContents;

/** 通过追踪非透明纹素，为平面物品精灵生成像素级精确的剪影。 */
public final class OutlineSilhouette {
   private static final Map<CacheKey, List<Quad>> CACHE = new ConcurrentHashMap<>();
   /** 缓存上限：与 {@code FaceHullBuilder#build} 的缓存同理，滑杆长期改值时封顶，超限整表清空。 */
   private static final int CACHE_MAX = 1024;

   /**
    * 平面剪影薄片沿 z（视线方向）的<b>半厚</b>（模型单位）。取 {@code 0.5}：平面物品自身的板厚就是
    * {@code z ∈ [7.5, 8.5]}，于是薄片前表面（{@code box()} 一律钳到 maxZ）与本体前表面<b>严格共面</b>。
    *
    * <p>为什么必须共面：条带向内只吃进 {@code inset = 0.02} 个纹素，内沿本来就骑在本体剪影的边界上。薄片比本体
    * 靠前 δ 时透视会把它放大 δ/8，内沿被推出剪影之外（早先 δ = 0.26 + thickness ≈ 0.20，剑在屏幕上 60px 宽时
    * 约 0.7px），那 0.7px 落在本体轮廓之外、本体再怎么重绘也盖不到 → 剪影内侧多出一圈缝；光影 TAA 每帧横向
    * 平移 ±0.33px，又让这圈缝逐帧在“贴着本体 / 露出背景”之间翻转，于是内侧轮廓一出现就闪。共面之后内沿与
    * 本体剪影在同一条投影线上，本体（后画、GEQUAL 等值即过）必然盖住它，抖动也就无东西可露。
    *
    * <p>早先这里写成 {@code 0.26 + thickness}（本想对齐盔甲的“侧面壁厚”），但 {@code box()} 会把整个盒钳到 maxZ、
    * 根本没有侧面壁，这个前移量唯一实际作用就是把内沿推出剪影。外圈宽度由平面内的 thickness 定，与它无关。
    */
   private static final float BASE_HALF_DEPTH = 0.5F;

   private OutlineSilhouette() {
   }

   public static List<OutlineHull> toHulls(List<Quad> quads) {
      List<OutlineHull> hulls = new ArrayList<>(quads.size());

      for(Quad quad : quads) {
         hulls.add(OutlineHull.ofBox(quad));
      }

      return hulls;
   }

   public static void clearCache() {
      CACHE.clear();
   }

   /** 贴图像素密度：HD 贴图按比例放大边条宽度，保持屏幕上的视觉粗细一致。 */
   private static float densityFactor(int textureWidth) {
      return Math.min((float)textureWidth / 16.0F, 16.0F);
   }

   public static List<Quad> build(SpriteContents sprite, float thicknessPixels) {
      if (CACHE.size() > CACHE_MAX) {
         CACHE.clear();
      }
      return CACHE.computeIfAbsent(new CacheKey(sprite, thicknessPixels), (key) -> compute(key.sprite(), key.thickness()));
   }

   /**
    * 沿 alpha 剪影追出一圈“等宽、轴对齐”的描边薄条（span 边条 + corner 角块），z 取绕物品平面的一层<b>薄壳</b>。
    *
    * <p>忠实对齐参考模组 custom-glow-enchantment-outline 的 {@code OutlineSilhouette.compute}：它用
    * {@link OutlineTracer#trace} 而非任何圆盘膨胀 / 3D 挤出 / 逐面朝向剔除——后者会把 16×16 剪影的阶梯斜边胀成一坨坨
    * 立体方块，观感很差。这里保持薄壳 + 边界追条，本体重绘再盖住内圈，只剩最外圈干净等宽轮廓。
    */
   private static List<Quad> compute(SpriteContents sprite, float thicknessPixels) {
      int width = sprite.width();
      int height = sprite.height();
      int frame = sprite.getUniqueFrames().isEmpty() ? 0 : sprite.getUniqueFrames().getInt(0);
      float unitX = 16.0F / (float)width;
      float unitY = 16.0F / (float)height;
      float thickness = thicknessPixels * densityFactor(width) * unitX;
      float inset = 0.02F * unitX;
      // 薄片与本体自身板厚（z∈[7.5,8.5]）完全重合：maxZ 落在本体前表面上，内沿才能被本体重绘盖住。
      float z1 = 8.0F - BASE_HALF_DEPTH;
      float z2 = 8.0F + BASE_HALF_DEPTH;
      return OutlineTracer.trace(width, height, (col, row) -> !sprite.isTransparent(frame, col, height - 1 - row),
          0.0F, 0.0F, unitX, unitY, thickness, inset, z1, z2);
   }

   public static record Quad(float x1, float y1, float x2, float y2, float z1, float z2) {
   }

   private static record CacheKey(SpriteContents sprite, float thickness) {
   }
}
