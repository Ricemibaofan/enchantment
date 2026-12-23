package com.outline.client.render.with_shader.first_person;

import com.outline.client.render.common.OutlineQueue;
import com.outline.client.render.common.pipeline.OutlineHullRenderTypes;

/**
 * 格子：开光影 · 第一人称 · PACK3D（材质包把 2D 物品 3D 化的那类兼容支路，如不死图腾）。
 *
 * <p>配方与 {@code ShaderFirstTool} 完全相同：环在 Iris 手部通道内当场写进 G-buffer，背面条带交回本体真深度
 * 剔除，环色盖住的那圈内沿再由真实光照的本体重绘盖回来。
 *
 * <p>这一格正是「旧恒可见管线会把线条画粗」最明显的场景 —— 材质包把 2D 物品 3D 化后模型有多个面，
 * 背面条带在链尾没有任何东西可剔，在手部通道里则天然被正面挡掉。
 */
public final class ShaderFirstPack3d {
   private ShaderFirstPack3d() {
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
