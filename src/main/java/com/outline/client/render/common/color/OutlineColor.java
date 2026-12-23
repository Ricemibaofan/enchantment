package com.outline.client.render.common.color;

import com.outline.client.config.OutlineConfig;
import com.outline.client.render.common.rule.OutlineStyle;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/**
 * 按 {@link Feature} 解析描边颜色与厚度。通用物品（白名单里无视附魔强制描边的条目，如不死图腾）在手持/世界通道
 * 用专属调色板；GUI 图标则和其他图标一样归图标组。
 */
public final class OutlineColor {
   private static final RainbowClock RAINBOW_CLOCK = new RainbowClock();

   private OutlineColor() {
   }

   /** 描边使用方：决定套用哪套开关/厚度/颜色。 */
   public enum Feature {
      HELD,
      GENERAL,
      ARMOR,
      GUI
   }

   /**
    * 通用物品只在手持/世界通道用专属调色板，GUI 图标留在图标组。
    *
    * <p>盔甲是例外：无论手持、展示框、掉落还是 GUI 图标，盔甲堆叠一律解析为 {@link Feature#ARMOR}，
    * 始终借用盔甲组的颜色与厚度，不因不在穿戴状态而变成工具色。
    */
   private static Feature resolve(Feature feature, ItemStack stack) {
      if (feature != Feature.ARMOR && OutlineStyle.isArmorItem(stack)) {
         return Feature.ARMOR;
      }
      return feature == Feature.HELD && OutlineStyle.isGeneral(stack) ? Feature.GENERAL : feature;
   }

   public static float thicknessPixels(Feature feature, ItemStack stack) {
      OutlineConfig config = OutlineConfig.INSTANCE;
      return switch (resolve(feature, stack)) {
         case GENERAL -> config.generalThicknessPixels();
         case ARMOR -> config.armorThicknessPixels();
         // GUI 图标厚度固定，不跟随工具/厚度滑杆。
         case GUI -> config.guiThicknessPixels();
         case HELD -> config.thicknessPixels();
      };
   }

   public static float thicknessPixels(ItemStack stack) {
      return thicknessPixels(Feature.HELD, stack);
   }

   private static String rainbowMode(Feature feature, OutlineConfig config) {
      return switch (feature) {
         case GENERAL -> config.generalRainbowMode;
         case ARMOR -> config.armorRainbowMode;
         case GUI -> config.guiRainbowMode;
         case HELD -> config.rainbowMode;
      };
   }

   private static int baseRgb(Feature feature, OutlineConfig config) {
      return switch (feature) {
         case GENERAL -> config.generalColorRgb();
         case ARMOR -> config.armorColorRgb();
         case GUI -> config.guiColorRgb();
         case HELD -> config.colorRgb();
      };
   }

   /**
    * 非法/缺失颜色的兜底：直接由 {@link OutlineConfig#DEFAULT_COLOR_HEX} 解出来，不再手写一份十六进制字面量，
    * 以免两边默认色不同步。颜色解析本身归 {@link OutlineConfig#parseRgbOrDefault}（已预编译格式判定、结果按串缓存）。
    */
   private static final int FALLBACK_RGB = OutlineConfig.parseRgb(OutlineConfig.DEFAULT_COLOR_HEX);

   /** 描边颜色：一律全不透明（各通道、开关光影保持一致，透明度差异已取消）。 */
   public static int colorAt(Feature feature, ItemStack stack) {
      OutlineConfig config = OutlineConfig.INSTANCE;
      Feature effective = resolve(feature, stack);
      String mode = rainbowMode(effective, config);
      int rgb;
      if ("global".equals(mode)) {
         float[] c = RAINBOW_CLOCK.rgb(effective == Feature.GENERAL);
         rgb = (int)(c[0] * 255.0F) << 16 | (int)(c[1] * 255.0F) << 8 | (int)(c[2] * 255.0F);
      } else {
         rgb = baseRgb(effective, config);
      }

      // 白名单单条目自定义色覆盖分组调色板（含彩虹）；GUI 图标与穿戴盔甲仍用各自的全局色。
      if (effective != Feature.GUI && effective != Feature.ARMOR) {
         String custom = config.whitelistColorHex(OutlineStyle.itemId(stack));
         if (custom != null) {
            rgb = OutlineConfig.parseRgbOrDefault(custom, FALLBACK_RGB);
         }
      }

      return ARGB.color(255, rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255);
   }

   static final class RainbowClock {
      private long last = System.currentTimeMillis();
      private double weaponsPhase;
      private double generalPhase;

      RainbowClock() {
         this.weaponsPhase = (double)this.last;
         this.generalPhase = (double)this.last;
      }

      private static double rate(float speed) {
         return Math.pow((double)8.0F, (double)(speed - 0.5F) * (double)2.0F);
      }

      float[] rgb(boolean general) {
         OutlineConfig config = OutlineConfig.INSTANCE;
         long now = System.currentTimeMillis();
         long delta = now - this.last;
         if (delta > 0L) {
            this.last = now;
            this.weaponsPhase += (double)delta * rate(config.rainbowSpeed);
            this.generalPhase += (double)delta * rate(config.generalRainbowSpeed);
         }

         return rainbowRgb((long)(general ? this.generalPhase : this.weaponsPhase));
      }
   }

   /** 把滚动时间偏移转成彩虹 RGB（8ms 走 1 度色相）。 */
   private static float[] rainbowRgb(long millis) {
      float hue = (float)((double)millis / (double)8.0F % (double)360.0F / (double)360.0F);
      int packed = Mth.hsvToRgb(hue, 1.0F, 1.0F);
      return new float[]{(packed >> 16 & 255) / 255.0F, (packed >> 8 & 255) / 255.0F, (packed & 255) / 255.0F};
   }
}
