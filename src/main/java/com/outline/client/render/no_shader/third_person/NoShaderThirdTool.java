package com.outline.client.render.no_shader.third_person;

import com.outline.client.render.common.OutlineQueue;
import com.outline.client.render.common.pipeline.OutlineHullRenderTypes;

/** Cell: shader off, second / third person, TOOL. Hull then opaque body redraw (merge / bias handled by the shared loop). */
public final class NoShaderThirdTool {
   private NoShaderThirdTool() {
   }

   public static void paint(OutlineQueue.Entry entry, boolean skipHull) {
      if (!skipHull) {
         OutlineQueue.drawHull(entry, OutlineHullRenderTypes.hull());
      }
      if (OutlineQueue.hasBodyCover(entry)) {
         OutlineQueue.drawBody(entry, true, OutlineQueue.glowFullbright(entry));
      }
   }
}