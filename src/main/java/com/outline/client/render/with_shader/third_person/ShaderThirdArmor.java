package com.outline.client.render.with_shader.third_person;

import com.outline.client.render.common.OutlineQueue;
import com.outline.client.render.common.pipeline.OutlineHullRenderTypes;

/** Cell: shader on, second / third person, ARMOR. Hull then screen-copy body restore (merge / bias handled by the shared loop). */
public final class ShaderThirdArmor {
   private ShaderThirdArmor() {
   }

   public static void paint(OutlineQueue.Entry entry, boolean skipHull) {
      if (!skipHull) {
         // 链尾环走等效 tonemap 支向第一人称对齐（穿戴盔甲走 ENTITIES_CUTOUT 已吃链，不在此列），理由见 ShaderThirdTool。
         OutlineQueue.drawHull(entry, OutlineHullRenderTypes.hullToned());
      }
      if (OutlineQueue.hasBodyCover(entry)) {
         // 走到这里的只有展示框里的盔甲（手持盔甲件 hasBodyCover 为假）：本体盖回同为屏幕拷贝，
         // 取回的就是光影自己画的纹饰与流光，理由见 ShaderThirdTool。
         OutlineQueue.drawBodyFromScreen(entry);
      }
   }
}