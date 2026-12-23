package com.outline.client.config;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.NativeImage.Format;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

public class ColorPickerScreen extends Screen {
   private static final int PANEL_W = 192;
   private static final int PANEL_H = 128;
   private static final int SWATCH_SIZE = 20;
   private static final int SWATCH_GAP = 10;
   private final Screen parent;
   private final Consumer<String> onPick;
   private int panelX;
   private int panelY;
   private Identifier gradientTexture;
   private int lastPickedRgb = -1;

   private ColorPickerScreen(Screen parent, String initialHex, Consumer<String> onPick) {
      super(Component.translatable("screen.enchantment-outline.config.pick_color"));
      this.parent = parent;
      this.onPick = onPick;
      this.lastPickedRgb = OutlineConfig.parseRgbOrDefault(initialHex, -1);
   }

   public static void open(Screen parent, String initialHex, Consumer<String> onPick) {
      Minecraft.getInstance().setScreenAndShow(new ColorPickerScreen(parent, initialHex, onPick));
   }

   protected void init() {
      this.panelX = (this.width - PANEL_W) / 2;
      this.panelY = (this.height - PANEL_H) / 2;
      this.gradientTexture = this.buildGradientTexture();
   }

   private Identifier buildGradientTexture() {
      NativeImage image = new NativeImage(Format.RGBA, PANEL_W, PANEL_H, false);

      for (int y = 0; y < PANEL_H; ++y) {
         float v = (float)y / (PANEL_H - 1);

         for (int x = 0; x < PANEL_W; ++x) {
            float u = (float)x / (PANEL_W - 1);
            int rgb = colorAt(u, v);
            int r = rgb >> 16 & 255;
            int g = rgb >> 8 & 255;
            int b = rgb & 255;
            image.setPixelABGR(x, y, -16777216 | b << 16 | g << 8 | r);
         }
      }

      Identifier id = Identifier.fromNamespaceAndPath("enchantment_outline", "dynamic/color_picker_gradient");
      Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "custom_glow_color_picker", image));
      return id;
   }

   private static int colorAt(float u, float v) {
      float hue = 360.0F * u;
      float s;
      float val;
      if (v <= 0.5F) {
         s = 1.0F;
         val = 2.0F * v;
      } else {
         val = 1.0F;
         s = 2.0F * (1.0F - v);
      }

      return hsvToRgb(hue, s, val);
   }

   private static int hsvToRgb(float hueDeg, float s, float v) {
      float h = hueDeg % 360.0F;
      if (h < 0.0F) {
         h += 360.0F;
      }

      float c = v * s;
      float x = c * (1.0F - Math.abs(h / 60.0F % 2.0F - 1.0F));
      float m = v - c;
      float r1;
      float g1;
      float b1;
      if (h < 60.0F) {
         r1 = c;
         g1 = x;
         b1 = 0.0F;
      } else if (h < 120.0F) {
         r1 = x;
         g1 = c;
         b1 = 0.0F;
      } else if (h < 180.0F) {
         r1 = 0.0F;
         g1 = c;
         b1 = x;
      } else if (h < 240.0F) {
         r1 = 0.0F;
         g1 = x;
         b1 = c;
      } else if (h < 300.0F) {
         r1 = x;
         g1 = 0.0F;
         b1 = c;
      } else {
         r1 = c;
         g1 = 0.0F;
         b1 = x;
      }

      int r = Mth.clamp(Math.round((r1 + m) * 255.0F), 0, 255);
      int g = Mth.clamp(Math.round((g1 + m) * 255.0F), 0, 255);
      int b = Mth.clamp(Math.round((b1 + m) * 255.0F), 0, 255);
      return r << 16 | g << 8 | b;
   }

   public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
      double mouseX = event.x();
      double mouseY = event.y();
      if (mouseX >= (double)this.panelX && mouseX < (double)(this.panelX + PANEL_W) && mouseY >= (double)this.panelY && mouseY < (double)(this.panelY + PANEL_H)) {
         float u = Mth.clamp((float)(mouseX - (double)this.panelX) / (PANEL_W - 1), 0.0F, 1.0F);
         float v = Mth.clamp((float)(mouseY - (double)this.panelY) / (PANEL_H - 1), 0.0F, 1.0F);
         int rgb = colorAt(u, v);
         this.lastPickedRgb = rgb;
         this.onPick.accept(String.format(Locale.ROOT, "#%02X%02X%02X", rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255));
         return true;
      } else {
         this.onClose();
         return true;
      }
   }

   public void onClose() {
      if (this.gradientTexture != null) {
         Minecraft.getInstance().getTextureManager().release(this.gradientTexture);
         this.gradientTexture = null;
      }

      Minecraft.getInstance().setScreenAndShow(this.parent);
   }

   public boolean isPauseScreen() {
      return false;
   }

   public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
      this.extractTransparentBackground(graphics);
   }

   public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
      super.extractRenderState(graphics, mouseX, mouseY, partialTick);
      graphics.centeredText(this.font, this.title, this.width / 2, this.panelY - 14, -1);
      graphics.outline(this.panelX - 1, this.panelY - 1, PANEL_W + 2, PANEL_H + 2, -1);
      graphics.blit(RenderPipelines.GUI_TEXTURED, this.gradientTexture, this.panelX, this.panelY, 0.0F, 0.0F, PANEL_W, PANEL_H, PANEL_W, PANEL_H);
      if (this.lastPickedRgb >= 0) {
         int swatchX = this.panelX + PANEL_W + SWATCH_GAP;
         int swatchY = this.panelY;
         graphics.fill(swatchX, swatchY, swatchX + SWATCH_SIZE, swatchY + SWATCH_SIZE, -16777216 | this.lastPickedRgb);
         graphics.outline(swatchX, swatchY, SWATCH_SIZE, SWATCH_SIZE, -1);
      }

   }
}
