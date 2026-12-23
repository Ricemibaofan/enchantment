package com.outline.client.render.common.stage;

import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.opengl.GlTextureView;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30C;

/**
 * 开光影链尾（popMatrix 之后）重放前的状态恢复：主帧缓冲深度 + 相机 model-view。
 *
 * <p><b>深度</b>：字节码实锤 Iris 的 finalizeLevelRendering 把后链合成结果经自建无深度附件的 colorHolder FBO
 * 回拷进主目标颜色纹理，结束时不会把“color+depth 完整”的默认 FBO 绑回去。此时 hull 管线的
 * GREATER_THAN_OR_EQUAL 深度测试恒通过 → 环盒背面穿透本体重绘（盔甲件还整段跳过重绘），描边糊成
 * 白色粗块。这里用主目标自己的 colorTextureView/depthTextureView 的原生 id 重建完整 FBO 并绑定。
 *
 * <p><b>model-view</b>：vanilla LevelRenderer.render 的顺序是 pushMatrix → execute → popMatrix，那对
 * Matrix4fStack 就是 {@link RenderSystem#getModelViewStack()}，popMatrix 弹掉的正是相机 model-view。关光影
 * 重放挂在 execute 之后（popMatrix 之前）→ model-view 仍在，位置正确；开光影为躲 Iris 回拷只能挂到
 * popMatrix 之后，此时 model-view 已被弹空 → 整条重放（环+本体）偏到别处（“多出来一把没开光影的工具”的根因）。
 * 因此在 execute 之后这个 model-view 仍正确的干净点先 {@link #captureModelView()} 存一份，链尾绘制前压回栈、
 * 画完弹栈，使开光影链尾重放拿到与关光影 execute 后完全相同的 model-view → 位置像素级一致。
 */
public final class OutlineChainTail {
   private static int fbo = -1;
   private static final Matrix4f savedModelView = new Matrix4f();
   private static boolean savedModelViewValid;
   private static boolean modelViewPushed;

   private OutlineChainTail() {
   }

   /** 在 execute 之后（model-view 仍为相机变换、尚未被 popMatrix 弹掉）捕获当前 model-view，供链尾重放恢复。 */
   public static void captureModelView() {
      savedModelView.set(RenderSystem.getModelViewMatrixCopy());
      savedModelViewValid = true;
   }

   /** 把绘制目标重绑为“主目标颜色 + 主目标深度”的完整 FBO，并压回捕获的 model-view；拿不到 GL 纹理视图时静默跳过。 */
   public static void bindMainDepth() {
      RenderTarget target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
      if (!bindMainFramebuffer(target)) {
         return;
      }
      if (savedModelViewValid) {
         RenderSystem.getModelViewStack().pushMatrix().set(savedModelView);
         modelViewPushed = true;
      }
   }

   /**
    * 在<b>不动矩阵栈</b>的前提下，把绘制目标临时切到那张“主目标颜色 + 主目标深度”的完整 FBO 跑一段绘制，
    * 结束时把视口与帧缓冲绑定都恢复到调用前原本那一套。
    *
    * <p>给「需要在<b>主</b>深度缓冲上留痕迹，但当时绑着的是光影 gbuffer」的时机用（第一人称手的
    * 深度标记，见 {@link HandDepthMark}）。与 {@link #bindMainDepth()} 的区别只在：这里既不压世界 model-view
    * （调用方要用当时 live 的手部矩阵），也不把绑定清成默认 0（那会把 Iris 手部通道的绘制目标弄丢）。
    */
   public static void runOnMainDepthBuffer(Runnable geometry) {
      RenderTarget target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
      int previous = GL11.glGetInteger(GL30C.GL_FRAMEBUFFER_BINDING);
      int[] previousViewport = new int[4];
      GL11.glGetIntegerv(GL11.GL_VIEWPORT, previousViewport);
      if (!bindMainFramebuffer(target)) {
         return;
      }
      try {
         geometry.run();
      } finally {
         GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, previous);
         GlStateManager._viewport(previousViewport[0], previousViewport[1], previousViewport[2], previousViewport[3]);
      }
   }

   /** 绑定（必要时先创建）那张完整主帧缓冲并设好视口；拿不到 GL 纹理视图时返回 {@code false}。 */
   private static boolean bindMainFramebuffer(RenderTarget target) {
      if (!(target.getColorTextureView() instanceof GlTextureView color)
         || !(target.getDepthTextureView() instanceof GlTextureView depth)) {
         return false;
      }
      if (fbo < 0) {
         fbo = GL30C.glGenFramebuffers();
      }
      GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, fbo);
      GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL30C.GL_TEXTURE_2D, color.glId(), 0);
      GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_DEPTH_ATTACHMENT, GL30C.GL_TEXTURE_2D, depth.glId(), 0);
      GlStateManager._viewport(0, 0, target.width, target.height);
      return true;
   }

   /** 弹回 model-view、还原默认帧缓冲绑定（FBO 对象保留复用）。 */
   public static void unbindMainDepth() {
      if (modelViewPushed) {
         RenderSystem.getModelViewStack().popMatrix();
         modelViewPushed = false;
      }
      GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, 0);
   }

   /**
    * 本体满亮重绘与其描边环共用的“朝相机微平移”深度偏置。
    *
    * <p>开光影链尾重放的满亮本体与原版本体完全共面，但原版 gbuffer 深度带 Photon TAA 逐帧抖动、我们的重绘不带，
    * 两者在同一批像素上逐帧交替胜出 → 整把剑高频闪烁。polygon offset 的 units 步进（~1/2^24）盖不过 ~1e-3 量级的
    * 抖动深度差，故改用 world 空间固定 epsilon 的视空间平移：把本体沿视空间 +Z（反向深度下=更靠近相机=深度值更大）
    * 推 {@value #BODY_DEPTH_BIAS} 格，稳定压过抖动又不大于真实前景间距，观感不偏移、遮挡仍正确。
    *
    * <p>描边环同样推偏置（见 {@code OutlineDeferred.drawListOrdered}）：环不写深度、条带只沿剪影向外胀，掠射角下
    * 1px 环带整条压在 TAA 逐帧抖动的本体剪影上，不推就逐帧「画/不画」翻转闪烁；N 段重构后剪影内部已无条带，
    * 早先“内侧带被顶前成剑柄横线”的顾虑随之消失，剪影内的环带仍由随后不透明本体重绘盖掉。
    */
   private static final float BODY_DEPTH_BIAS = 0.02F;

   public static void pushDepthBiasToCamera() {
      Matrix4f biased = new Matrix4f().translate(0.0F, 0.0F, BODY_DEPTH_BIAS).mul(RenderSystem.getModelViewMatrixCopy());
      RenderSystem.getModelViewStack().pushMatrix().set(biased);
   }

   public static void popDepthBias() {
      RenderSystem.getModelViewStack().popMatrix();
   }
}
