package com.outline.client.render.with_shader.first_person;

import com.outline.client.render.common.OutlineQueue;
import com.outline.client.render.common.pipeline.OutlineHullRenderTypes;

/**
 * 格子：开光影 · 第一人称 · ARMOR。
 *
 * <p>与 {@code ShaderFirstTool} 同一配方：环在 Iris 手部通道内当场写进 G-buffer，背面条带靠本体真深度剔掉
 * （细节见该类注释）。这一格<b>不</b>重绘本体：能走到这里的只有第一人称主手（副手在 {@code captureHand}
 * 已整条丢弃），而盔甲件手持时的重绘本来就被 {@code OutlineQueue.drawItem} 的盔甲白名单取消（那是为了保留
 * 原版锻造纹饰 + 附魔流光），开关光影在这一条上行为一致。多层提交（基础层 + trim 层）的环合并由共用循环的
 * {@code skipHull} 判据把关。
 */
public final class ShaderFirstArmor {
   private ShaderFirstArmor() {
   }

   public static void paint(OutlineQueue.Entry entry, boolean skipHull) {
      if (!skipHull) {
         OutlineQueue.drawHull(entry, OutlineHullRenderTypes.shaderHand());
      }
   }
}
