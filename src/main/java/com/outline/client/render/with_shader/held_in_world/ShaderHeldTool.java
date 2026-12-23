package com.outline.client.render.with_shader.held_in_world;

import com.outline.client.render.common.OutlineQueue;
import com.outline.client.render.common.pipeline.OutlineHullRenderTypes;

/**
 * 格子：开光影 · 自己第三人称手持 · TOOL。
 *
 * <p>与 {@code ShaderFirstTool} <b>同一份配方</b>：环登记给 Iris 的 {@code BASIC_COLOR}、当场写进 G-buffer，
 * 画完环后紧跟一次<b>本体重绘</b>。两步各解决一半问题：
 * <ul>
 *   <li><b>为何要进链前</b>：这一圈像素和手上那圈走同一条光影协议（材质保留号 200 → d4 直通自发光 → bloom →
 *       tonemap），出后链的颜色与亮度才会一致；</li>
 *   <li><b>为何要重绘本体</b>：{@code OutlineGeometry.box} 发的是完整 6 面盒，压在剪影内的那个面比本体平面更朝
 *       相机 → 它在任何视角都能过深度测试。第一人称那格靠随后的本体重绘把那一窄条盖回来，链前这一格需要
 *       同一个盖回动作（盔甲的 FILL 剪影更是整片填充、完全依赖重绘挖内部）。</li>
 * </ul>
 *
 * <p>重绘参数与 {@code ShaderFirstTool} 逐位相同，而<b>不是</b>链尾那格的 {@code (true, glowFullbright)}：
 * 这批像素落在延迟链之<b>前</b>，会和周围几何一起被 d4 重新打光，满亮只会让本体在光影世界里凭空发白；
 * 自绘流光层未登记给 Iris，写进去的色会被 d4 整幅覆盖，补了等于没补（两条结论均见 {@code ShaderFirstTool}）。
 * 早先在本格试过补重绘，当时用的就是链尾那套满亮参数，表现为整条剑身发白 —— 那是参数错，不是重绘错。
 *
 * <p>时机与矩阵（与其它链前格一致，均不影响观感配方）：不在 Iris 手部通道，而是主帧图 execute 之后、Iris
 * {@code finalizeLevelRendering} 之前 —— 那一段绑着的仍是同一张 G-buffer（{@code HandRenderer} 只换投影矩阵、
 * 从不重绑）；live 的是世界相机 model-view 与带抖动的世界投影，而不是手部那套压缩深度的投影。
 *
 * <p>不推深度偏置：环此刻与周围几何共用同一份逐帧顶点抖动，相对位置每帧不变；{@code 0.02} 格那份偏置只属于
 * 链尾（那里没有抖动可共用）。
 *
 * <p><b>本配方当前未生效</b>：{@code OutlineQueue.HELD_IN_CHAIN_ENABLED} 为关（2026-11-06 实测：开闸后颜色虽与
 * 第一人称统一，但环进世界 G-buffer 会被 bloom 晕出一层“最里层深色贴图”（B10），观感退化，回退）。
 * 基础设施全套保留：开闸即恢复本格落笔。第三人称环颜色统一现改走链尾等效 tonemap 近似（见
 * {@code OutlineHullRenderTypes#hullToned()}），不依赖本闸。
 */
public final class ShaderHeldTool {
   private ShaderHeldTool() {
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
