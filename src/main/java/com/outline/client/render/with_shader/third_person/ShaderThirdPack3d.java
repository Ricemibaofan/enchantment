package com.outline.client.render.with_shader.third_person;

import com.outline.client.render.common.OutlineQueue;
import com.outline.client.render.common.pipeline.OutlineHullRenderTypes;

/** Cell: shader on, second / third person, PACK3D. Hull then screen-copy body restore (merge / bias handled by the shared loop). */
public final class ShaderThirdPack3d {
   private ShaderThirdPack3d() {
   }

   public static void paint(OutlineQueue.Entry entry, boolean skipHull) {
      if (!skipHull) {
         // 链尾环走等效 tonemap 支向第一人称对齐，理由见 ShaderThirdTool。
         OutlineQueue.drawHull(entry, OutlineHullRenderTypes.hullToned());
      }
      if (OutlineQueue.hasBodyCover(entry)) {
         // 本体盖回同为屏幕拷贝，理由见 ShaderThirdTool：取回的就是光影自己画的本体与流光。
         OutlineQueue.drawBodyFromScreen(entry);
      }
   }
}