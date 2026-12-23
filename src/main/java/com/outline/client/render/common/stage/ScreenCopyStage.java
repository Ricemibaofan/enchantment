package com.outline.client.render.common.stage;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.opengl.GlTextureView;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30C;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 链尾屏幕拷贝的 GL 侧设施：开光影链尾在<b>画环之前</b>把主帧缓冲整幅拷进一张自有的 RGBA8 纹理，
 * 随后「本体重绘」那一笔换成屏幕拷贝管线（{@code BodyScreenCopyRenderTypes}），逐像素取回光影后链
 * 已经合成好的画面。
 *
 * <p>为什么要这张拷贝：第三人称世界物品（手持 / 展示框 / 掉落）的本体本来就是光影在链<b>前</b>画的普通
 * 世界几何，链尾的满亮重绘把它连光影的光照、tonemap 与光影自己的流光一起盖成了扁平高饱和色 —— 与第一人称
 * （本体走手部通道进延迟链）观感不一致。拷贝取回的就是光影画的那份像素，而描边环照旧在链尾直出原始色、
 * 一步不进光影链（B10 的教训：环进 G-buffer 会被 bloom / TAA 糊掉，所以只搬本体、不搬环）。
 *
 * <p>纹理经 {@link TextureManager#register} 挂在自己的 {@link #TEXTURE_ID} 下，管线用
 * {@code withTexture("Sampler0", TEXTURE_ID)} 正常解析（{@code RenderSetup.prepareTextures} 字节码实锤走
 * {@code getTexture(id).getTextureView()}），不必绕开 vanilla 的 RenderType 体系。拷贝用裸 GL blit，与
 * {@link OutlineChainTail} 同一套做法：读「当时绑定的帧缓冲」（链尾已绑好主 color+depth），画到自建
 * 只含这张纹理的 FBO。
 */
public final class ScreenCopyStage {
   private static final Logger LOGGER = LoggerFactory.getLogger("EnchantmentOutline/ScreenCopy");
   public static final Identifier TEXTURE_ID = Identifier.fromNamespaceAndPath("enchantment_outline", "screen_copy");

   /** 注册进 TextureManager 的壳：字段由本类在创建 / 重建纹理时刷新。 */
   private static final class CopyTexture extends AbstractTexture {
      CopyTexture(GpuTexture texture, GpuTextureView view) {
         this.texture = texture;
         this.textureView = view;
         this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
      }

      void update(GpuTexture texture, GpuTextureView view) {
         releaseTextures();
         this.texture = texture;
         this.textureView = view;
      }
   }

   private static CopyTexture registered;
   private static int width;
   private static int height;
   private static int drawFbo = -1;
   /** 上一次 capture 失败原因只报一次状态，不在渲染循环里刷屏。 */
   private static boolean unavailableLogged;

   private ScreenCopyStage() {
   }

   /** 拷贝是否可用：capture 成功建好纹理与目标 FBO 才为真；否则链尾格子回退旧的满亮重绘配方。 */
   public static boolean isReady() {
      return registered != null;
   }

   /**
    * 把<b>当前绑定的帧缓冲</b>颜色拷进自有纹理。必须在 {@link OutlineChainTail#bindMainDepth()} 之后、
    * 画任何环之前调用（此刻主 FBO 里正是光影后链合成完的最终画面）。任何一步拿不到 GL 纹理就静默放弃，
    * {@link #isReady()} 保持假，各格自动回退旧配方。
    */
   public static void capture() {
      RenderTarget target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
      if (!(target.getColorTextureView() instanceof GlTextureView)) {
         logUnavailableOnce();
         return;
      }
      int w = target.width;
      int h = target.height;
      if (w <= 0 || h <= 0) {
         return;
      }

      TextureManager manager = Minecraft.getInstance().getTextureManager();
      if (registered == null || width != w || height != h) {
         GpuTexture texture = RenderSystem.getDevice().createTexture(
            "enchantment-outline screen copy",
            GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
            GpuFormat.RGBA8_UNORM, w, h, 1, 1);
         GpuTextureView view = RenderSystem.getDevice().createTextureView(texture);
         if (registered == null) {
            registered = new CopyTexture(texture, view);
            manager.register(TEXTURE_ID, registered);
         } else {
            registered.update(texture, view);
         }
         width = w;
         height = h;
         if (drawFbo < 0) {
            drawFbo = GL30C.glGenFramebuffers();
         }
      }

      if (!(registered.getTexture() instanceof GlTexture glTexture)) {
         logUnavailableOnce();
         return;
      }

      int previousDraw = GL11.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
      int previousRead = GL11.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING);
      GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, drawFbo);
      GL30C.glFramebufferTexture2D(GL30C.GL_DRAW_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL30C.GL_TEXTURE_2D, glTexture.glId(), 0);
      GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, previousRead);
      GL30C.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
      GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, previousDraw);
      GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, previousRead);
   }

   private static void logUnavailableOnce() {
      if (!unavailableLogged) {
         unavailableLogged = true;
         LOGGER.warn("screen copy unavailable: main target is not a GL texture view; third-person body falls back to fullbright redraw");
      }
   }
}
