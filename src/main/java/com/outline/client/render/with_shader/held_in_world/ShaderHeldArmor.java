package com.outline.client.render.with_shader.held_in_world;

import com.outline.client.render.common.OutlineQueue;
import com.outline.client.render.common.pipeline.OutlineHullRenderTypes;

/**
 * 格子：开光影 · 自己第三人称手持 · ARMOR。
 *
 * <p>与 {@code ShaderFirstArmor} 同一配方：只画环，环登记给 Iris 的 {@code BASIC_COLOR} 落进链前的 G-buffer
 * （时机与矩阵的完整说明见 {@code ShaderHeldTool}）。这一格<b>不</b>重绘本体：盔甲件手持时的本体重绘本来就被
 * {@code OutlineQueue.drawItem} 的盔甲白名单取消（那是为了保留原版锻造纹饰 + 附魔流光），展示框
 * （{@code FIXED}）才例外，而展示框不走这一格 —— 与本格的开关无关，{@code hasBodyCover} 对手持盔甲直接为假。
 * 多层提交（基础层 + trim 层）的环合并仍由共用循环的 {@code skipHull} 判据把关。
 */
public final class ShaderHeldArmor {
   private ShaderHeldArmor() {
   }

   public static void paint(OutlineQueue.Entry entry, boolean skipHull) {
      if (!skipHull) {
         OutlineQueue.drawHull(entry, OutlineHullRenderTypes.shaderHand());
      }
   }
}
