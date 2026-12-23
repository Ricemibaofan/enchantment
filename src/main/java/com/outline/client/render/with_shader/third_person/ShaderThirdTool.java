package com.outline.client.render.with_shader.third_person;

import com.outline.client.render.common.OutlineQueue;
import com.outline.client.render.common.pipeline.OutlineHullRenderTypes;

/** Cell: shader on, second / third person, TOOL. Hull then screen-copy body restore (merge / bias handled by the shared loop). */
public final class ShaderThirdTool {
   private ShaderThirdTool() {
   }

   public static void paint(OutlineQueue.Entry entry, boolean skipHull) {
      if (!skipHull) {
         // 开光影链尾环走等效 tonemap 支：链尾直写的原始色会被第一人称的 exposure+ACES 拉开色差，
         // hullToned() 在链尾补上同款曲线向第一人称对齐（几何/深度/混合不变，无 B10 内晕）。
         OutlineQueue.drawHull(entry, OutlineHullRenderTypes.hullToned());
      }
      if (OutlineQueue.hasBodyCover(entry)) {
         // 本体盖回换成屏幕拷贝（2026-11-06）：取回的就是光影自己画的本体与流光，物品颜色与第一人称
         // 同源；环仍在上一步链尾直出，观感不变。拷贝不可用时内部自动回退旧的满亮重绘 + 自绘流光。
         OutlineQueue.drawBodyFromScreen(entry);
      }
   }
}