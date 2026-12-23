package com.outline.client.render.with_shader.held_in_world;

import com.outline.client.render.common.OutlineQueue;
import com.outline.client.render.common.pipeline.OutlineHullRenderTypes;

/**
 * 格子：开光影 · 自己第三人称手持 · PACK3D（材质包把 2D 物品 3D 化的那类兼容支路，如不死图腾）。
 *
 * <p>配方与 {@code ShaderHeldTool} 完全相同（环 → 本体重绘，重绘用真实光照且不补流光；时机 / 矩阵与
 * “为何必须重绘”的完整说明在那一格，此处不重复）。材质包把 2D 物品 3D 化后模型有多个面，
 * 多个面的环盒互相投影到对方剪影里，只画环时那些条带会落在物品表面上；本体重绘把它们盖回本体。
 */
public final class ShaderHeldPack3d {
   private ShaderHeldPack3d() {
   }

   public static void paint(OutlineQueue.Entry entry, boolean skipHull) {
      if (!skipHull) {
         OutlineQueue.drawHull(entry, OutlineHullRenderTypes.shaderHand());
      }
      if (OutlineQueue.hasBodyCover(entry)) {
         OutlineQueue.drawBody(entry, false, false);
      }
   }
}
