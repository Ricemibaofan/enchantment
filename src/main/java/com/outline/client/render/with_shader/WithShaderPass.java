package com.outline.client.render.with_shader;

import com.outline.client.render.common.OutlineQueue;
import com.outline.client.render.common.PassMode;
import com.outline.client.render.common.stage.IrisCompat;
import com.outline.client.render.common.stage.OutlineChainTail;
import com.outline.client.render.common.stage.ScreenCopyStage;

/**
 * 渲染轮廓层 · <b>开光影</b>通道。三个落点走两条时机，各自解决一个不同的错位：
 *
 * <p><b>链前（主帧图 execute 之后、Iris 后链之前）＝ 写进 G-buffer</b>。挂在这里的有两批像素：第一人称手持
 * （{@link #finishHand}，在 Iris 手部通道内当场）与本地玩家自己第二 / 三人称手持
 * （{@link #drawHeldInChain}，在 execute 之后当场）。字节码实锤 vanilla {@code LevelRenderer.render} 的顺序是
 * {@code execute → popMatrix}，Iris 把 {@code iris$endLevelRender}（手部通道 + {@code finalizeLevelRendering}
 * 整条后链）注入在 popMatrix <b>之前</b> —— 于是 execute 之后到后链之前那段，绑着的就是光影包自己那张
 * G-buffer（{@code HandRenderer} 只换投影矩阵、从不重绑，第一人称环能进延迟链就是这条证据的推论）。
 * 这两批像素因此和物体一起过 d4 / bloom / tonemap，观感与光影世界同源。
 *
 * <p>两批在<b>要不要重绘本体</b>上分叉，不是笔误：第一人称必须盖那一笔（剪影追出的条带向内也吃进半个带宽），
 * 而自己第三人称只搬描边 —— 它的本体是实体通道画的普通世界几何，早已把贴图 albedo 与真实材质号写进
 * G-buffer，链前再补一遍只会把物品那一片弄成描边色（逐格理由见 {@code ShaderHeldTool}）。
 *
 * <p><b>链尾（popMatrix 之后）＝ 躲开 Iris</b>。剩下的世界物品（展示框 / 掉落 / 别人手上的）只能挂在这里：
 * popMatrix 之后光影再也碰不到这些像素，于是环用 vanilla {@code core/position_color}（未登记给 Iris、不写
 * G-buffer）落原始色，观感与关光影逐像素一致。本体则不同：它本就是光影在链前画的普通世界几何，链尾的盖回
 * 那一笔自 2026-11-06 起改用<b>屏幕拷贝</b>取回光影合成的像素（{@link ScreenCopyStage} 与
 * {@code OutlineQueue#drawBodyFromScreen}），不再满亮重绘 —— 物品的颜色、光照与流光从此与第一人称同源，
 * 而环一步不进光影（B10：环进 G-buffer 会被 bloom / TAA 糊掉）。旧配方把本体也满亮直出，代价就是
 * “第三人称那把剑颜色与第一人称不一样”。
 *
 * <p>旧实现靠 {@code CameraSnapshot} 把手环矩阵搬去链尾，隔着一次时机与一套后处理，本体深度又不在链尾的
 * 深度缓冲里，只能把环的可见性改成恒通过 → 逐面环的背面条带全部落屏 → 线条比关光影粗一倍。
 *
 * <p>代价是链前两批环进 G-buffer 会吃延迟着色，由光影包侧 {@code [Enchantment Outline]} 协议兜住：材质保留号 200 →
 * d4 直通自发光 + c1 禁止半透明层覆盖（细节见 {@code OutlineHullRenderTypes#shaderHand()}）。
 */
public final class WithShaderPass {
   private WithShaderPass() {
   }

   /** 世界物品（展示框 / 掉落 / 别人手持）：链尾完整 FBO + 压回的世界相机下重放，环与本体一起推 0.02 格深度偏置。 */
   public static void drawWorld() {
      OutlineChainTail.bindMainDepth();
      // 画任何环之前把主帧缓冲拷一份：链尾的本体盖回要靠这张拷贝取回光影合成的像素（见 ScreenCopyStage）。
      if (OutlineQueue.hasWorldPending()) {
         ScreenCopyStage.capture();
      }
      // 开光影下本体要额外推偏置（B8：TAA 逐帧抖动只有光影链里有），且偏置只与本体重绘绑定，不给环。
      OutlineQueue.drawWorld(PassMode.SHADER);
      OutlineChainTail.unbindMainDepth();
   }

   /**
    * 链前：本地玩家自己第二 / 三人称手持的那件物品，在主帧图 execute 之后<b>当场</b>用 live 世界相机写进
    * G-buffer（为什么这个时机能进延迟链见类注释）。不开 {@code bindMainDepth}：那里绑着的已经是本体刚写完
    * 深度的那张 G-buffer，重绑一次反而把当时的绑定与视口弄丢（同 {@code HandDepthMark#stampIntoCurrentTarget}）。
    *
    * <p>环不写深度，链尾的世界重绘仍会啃掉重叠那一段，所以这一格也要补深度记号；与第一人称同一份几何、
    * 同一个 GEQUAL 判据，只是拿的是世界深度而不是手的压缩深度（{@code OutlineQueue#markRingDepth}）。
    */
   public static void drawHeldInChain() {
      OutlineQueue.drawHeldInPlace(PassMode.SHADER);
   }

   /**
    * 第一人称手持：本帧手部 feature flush 完之后<b>当场</b>用 live 手部矩阵落像素（由
    * {@code FeatureRenderDispatcherMixin} 在 Iris 手部通道内触发），之后手部条目即作废，不进链尾。
    *
    * <p>不能挪到链尾：字节码实锤 Iris 的 {@code HandRenderer} 只换投影矩阵（把 NDC z 压进靠近相机的
    * 那一段），既不绑帧缓冲也不动深度范围 —— 所以本体深度就写在上那张深度附件里，在手部通道内
    * {@code GEQUAL} 天然把逐面环的背面条带与压在剪影内的内沿剔掉，线条宽度与关光影逐像素同语义；
    * 而链尾只剩世界深度可用，拿它当判据要么整只环被身后那面墙剔掉、要么只能放开判据恒可见 → 背面条带
    * 全部落屏 → 线条比关光影粗一倍（旧方案就是踩在这上面）。
    *
    * <p>但环按设计不写深度，于是链尾的世界重绘（展示框等）会把重叠处那段手环涂掉；那一笔由
    * {@code OutlineQueue#markRingDepth} 在同一时机补上（机制见 {@code HandDepthMark}）。
    *
    * <p>Iris 的手分半透明两趟，只在 solid 那趟画环：translucent 那趟里 {@code canRender} 恒真，其内部提交会
    * 再采集一遍条目，若不丢掉就会重复印一遍（第一人称环叠两层变深）。所以那一趟整表丢弃。
    */
   public static void finishHand() {
      if (IrisCompat.isHandTranslucentPass()) {
         OutlineQueue.clearHand();
      } else {
         OutlineQueue.drawHandInPlace(PassMode.SHADER);
      }
   }
}
