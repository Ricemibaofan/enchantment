package com.outline.client.render.with_shader.first_person;

import com.outline.client.render.common.OutlineQueue;
import com.outline.client.render.common.pipeline.OutlineHullRenderTypes;

/**
 * 格子：开光影 · 第一人称 · TOOL。
 *
 * <p>这一格<b>不</b>在链尾重放，而是在 Iris 手部通道内当场把环写进 G-buffer（触发点与矩阵语义见
 * {@code WithShaderPass#finishHand}）。于是本体的深度就在深度缓冲里，逐面环的背面条带被深度测试自然剔掉 ——
 * 与关光影同一套遮挡判据，线条宽度自然一致。
 *
 * <p>仍要重绘本体：剪影追出的条带<b>向内也吃进半个带宽</b>（{@code OutlineSilhouette} 的 {@code inset}），
 * 那一窄条被环色盖住了，必须把本体盖回来，观感才与关光影同款。区别在光照与流光两项：
 * <ul>
 *   <li>用<b>真实光照</b>而非满亮——这批像素在延迟链之<b>前</b>落进 G-buffer，会和手上其余像素一起被 d4
 *       重新打光；满亮只会让手持物品在光影世界里凭空发白。</li>
 *   <li><b>不补自绘流光</b>——{@code OutlineGlintRenderTypes} 那条层没登记给 Iris，写进去的色会被 d4 整幅
 *       覆盖（延迟链只认 G-buffer 数据），补了等于没补；流光交给原版那次绘制与本体重绘覆盖范围之外的部分。</li>
 * </ul>
 *
 * <p>也不推深度偏置：旧方案推偏置是为了躲「链尾的环 vs 被 TAA 抖动的本体剪影」这个错位的参考系；环现在
 * 和本体在同一次手部绘制里、共用同一份逐帧抖动，相对位置每帧不变，再推反而制造新的错位。
 */
public final class ShaderFirstTool {
   private ShaderFirstTool() {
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
