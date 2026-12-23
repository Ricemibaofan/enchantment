package com.outline.client.render.no_shader.first_person;

import com.outline.client.render.common.OutlineQueue;
import com.outline.client.render.common.pipeline.OutlineHullRenderTypes;

/** Cell: shader off, first person (live matrices), PACK3D. Hull then opaque body redraw (merge / bias handled by the shared loop). */
public final class NoShaderFirstPack3d {
   private NoShaderFirstPack3d() {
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