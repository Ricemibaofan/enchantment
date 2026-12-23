package com.outline.client.geometry.armor;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 盔甲贴图的 CPU 侧 alpha 栅格：描边几何靠它在每个面上追出“实心 / 空心”的分界线。
 *
 * <p>为什么需要它。盔甲模型是轴对齐的方盒，而盔甲贴图把袖子、脸部开口这些形状画在贴图的 alpha 上；要让描边贴着
 * 画出来的形状走（包括脸部开口那一圈<b>内</b>边缘），就得知道每个纹素到底画没画。GPU 侧的 alpha cutout 只能把
 * 已经生成的几何裁掉，裁不出几何，所以这份信息必须拿到 CPU 上。
 *
 * <p>UV 约定：{@code ModelPart.Cube} 各面顶点里的 u/v 是直接喂给 VertexConsumer 的归一化坐标（整个贴图 0..1），
 * 故纹素索引 = {@code u * width}。{@link #solidAt} 因此收归一化 UV 而不是纹素号。
 *
 * <p>缓存按贴图 id 建立，资源重载时由 {@link #clearCache()} 清掉（下次访问重新读盘）。
 */
public final class ArmorTextureAlpha {
   private static final Logger LOGGER = LoggerFactory.getLogger("EnchantmentOutline/TextureAlpha");
   private static final Map<Identifier, ArmorTextureAlpha> CACHE = new ConcurrentHashMap<>();
   /** 与实体 cutout 管线 ALPHA_CUTOUT 0.1 等价的阈值：低于它的纹素实际画不出来，也就不算剪影的一部分。 */
   private static final int CUTOUT_ALPHA = 26;
   /** 读不到贴图时的退回栅格尺寸：全不透明，于是每个面描出一圈盒状轮廓，好过完全没有轮廓。 */
   private static final int FALLBACK_SIZE = 64;

   private final int width;
   private final int height;
   private final boolean[] opaque;

   private ArmorTextureAlpha(int width, int height, boolean[] opaque) {
      this.width = width;
      this.height = height;
      this.opaque = opaque;
   }

   public static ArmorTextureAlpha of(Identifier source) {
      return CACHE.computeIfAbsent(source, ArmorTextureAlpha::load);
   }

   public static void clearCache() {
      CACHE.clear();
   }

   /** 归一化 UV 落在哪个纹素就算哪个纹素；越界夹回贴图内（盔甲 UV 偶尔会压到贴图边缘）。 */
   public boolean solidAt(float u, float v) {
      int x = Math.clamp((int)Math.floor(u * (float)this.width), 0, this.width - 1);
      int y = Math.clamp((int)Math.floor(v * (float)this.height), 0, this.height - 1);
      return this.opaque[y * this.width + x];
   }

   /** 贴图像素宽：供逐面按 UV 跨度换算纹素格数（盾牌 / 三叉戟那种实体模型面走同一条 alpha 描边时要用）。 */
   public int width() {
      return this.width;
   }

   /** 贴图像素高。 */
   public int height() {
      return this.height;
   }

   private static ArmorTextureAlpha load(Identifier source) {
      try (TextureContents contents = TextureContents.load(Minecraft.getInstance().getResourceManager(), source)) {
         NativeImage image = contents.image();
         int width = image.getWidth();
         int height = image.getHeight();
         boolean[] opaque = new boolean[width * height];

         for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
               // getPixel 以 ARGB 打包，alpha 在最高字节。
               opaque[y * width + x] = image.getPixel(x, y) >>> 24 >= CUTOUT_ALPHA;
            }
         }

         return new ArmorTextureAlpha(width, height, opaque);
      } catch (IOException e) {
         // 读不到贴图时退回全不透明栅格（每个面描出盒状轮廓）；只在失败时记一条日志，正常加载不刷屏。
         LOGGER.warn("Failed to load armor texture {}, using all-opaque fallback", source, e);
         boolean[] allOpaque = new boolean[FALLBACK_SIZE * FALLBACK_SIZE];
         java.util.Arrays.fill(allOpaque, true);
         return new ArmorTextureAlpha(FALLBACK_SIZE, FALLBACK_SIZE, allOpaque);
      }
   }
}
