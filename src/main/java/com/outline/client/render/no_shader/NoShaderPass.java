package com.outline.client.render.no_shader;

import com.outline.client.render.common.PassMode;
import com.outline.client.render.common.stage.IrisCompat;
import com.outline.client.render.common.OutlineQueue;

/**
 * 渲染轮廓层 · <b>关光影</b>通道。
 *
 * <p>关光影时画面就是主帧缓冲本身，没有任何后链会再碰像素，所以：
 * <ul>
 *   <li>世界物品（第二、三人称手持 / 展示框 / 掉落）在 {@code LevelRenderer.render} 主帧图 execute 之后重放
 *       ——此时相机 model-view 还在栈上（vanilla 的 popMatrix 尚未发生），条目不需要自带快照；</li>
 *   <li>第一人称手持在 feature flush 完当场重放：Iris 不跑独立手部通道（{@code HandRenderer.ACTIVE} 恒 false），
 *       live 矩阵就是那次绘制真正用的矩阵，本体深度也在深度缓冲里；</li>
 *   <li>不需要朝相机推深度偏置（TAA 抖动只存在于光影链里）。</li>
 * </ul>
 */
public final class NoShaderPass {
   private NoShaderPass() {
   }

   /** 世界物品（第二、三人称）：execute 之后重放，不推偏置。 */
   public static void drawWorld() {
      OutlineQueue.drawWorld(PassMode.NO_SHADER);
   }

   /**
    * 第一人称手持：本帧所有 feature flush 完之后的收尾。
    *
    * <p>手部半透明通道里的那次提交要整表丢弃——那份条目属于 Iris 的手部延迟合成语义，当场画会重复。
    */
   public static void finishHand() {
      if (IrisCompat.isHandTranslucentPass()) {
         OutlineQueue.clearHand();
      } else {
         OutlineQueue.drawHandInPlace(PassMode.NO_SHADER);
      }
   }
}
