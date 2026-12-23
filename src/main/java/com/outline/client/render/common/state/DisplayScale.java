package com.outline.client.render.common.state;

import net.minecraft.util.Mth;
import org.joml.Vector3fc;

/** 记录当前物品展示缩放，用于补偿描边厚度。 */
public final class DisplayScale {
   /**
    * 厚度补偿的标称基准：模型空间厚度按 {@code 基准 / 实际缩放} 折算，使屏幕上的线条粗细与“以该基准缩放渲染”时不变。
    * 第一人称与第三人称<b>共用这一个基准</b>（早先两侧各用 0.68 / 0.85 两个参考值，导致同一物品的描边在两个视角
    * 一粗一细）；因此同一物品在两种视角下屏幕厚度一致。
    */
   private static final float REFERENCE_SCALE = 0.68F;
   private static float current = 1.0F;

   private DisplayScale() {
   }

   public static void set(Vector3fc scale) {
      current = (scale.x() + scale.y() + scale.z()) / 3.0F;
   }

   public static float factor() {
      float scale = current;
      if (!(scale > 0.01F)) {
         return 1.0F;
      }
      return Mth.clamp(REFERENCE_SCALE / scale, 0.25F, 4.0F);
   }
}
