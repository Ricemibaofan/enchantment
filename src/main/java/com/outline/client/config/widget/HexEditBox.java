package com.outline.client.config.widget;

import com.outline.client.config.OutlineConfig;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;

/** 十六进制颜色输入框：输入/粘贴按过滤器规范化、无边框自绘文字与光标、支持选区高亮。 */
public final class HexEditBox extends EditBox {
   private static final int CURSOR_COLOR = -3092272;
   private static final int SHADOW_COLOR = 1711276032;
   private final Font font;
   private int textColor = -2039584;
   private int maxLength = 32;
   private int highlightPos = 0;
   private long focusedAtMillis = Util.getMillis();
   private Predicate<String> filter = (value) -> true;

   public HexEditBox(Font font, int x, int y, int width, int height, Component message) {
      super(font, x, y, width, height, message);
      this.font = font;
   }

   public void setFilter(Predicate<String> filter) {
      this.filter = filter;
   }

   @Override
   public void setValue(String value) {
      if (this.filter == null || this.filter.test(value)) {
         super.setValue(value);
      }
   }

   @Override
   public void insertText(String input) {
      if (this.filter.test(input)) {
         super.insertText(input);
      }
   }

   @Override
   public void setTextColor(int color) {
      super.setTextColor(color);
      this.textColor = color;
   }

   @Override
   public void setMaxLength(int length) {
      super.setMaxLength(length);
      this.maxLength = length;
   }

   @Override
   public void setHighlightPos(int position) {
      super.setHighlightPos(position);
      this.highlightPos = Mth.clamp(position, 0, this.getValue().length());
   }

   @Override
   public void setFocused(boolean focused) {
      super.setFocused(focused);
      if (focused) {
         this.focusedAtMillis = Util.getMillis();
      }
   }

   @Override
   public boolean keyPressed(KeyEvent event) {
      if (this.canConsumeInput() && event.isPaste()) {
         String parsed = OutlineConfig.normalizeHex(Minecraft.getInstance().keyboardHandler.getClipboard());
         if (parsed != null) {
            this.setValue(parsed);
         }

         return true;
      } else if (this.canConsumeInput() && event.isCopy() && this.getHighlighted().isEmpty()) {
         Minecraft.getInstance().keyboardHandler.setClipboard(this.getValue());
         return true;
      } else {
         return super.keyPressed(event);
      }
   }

   @Override
   public void extractWidgetRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
      if (this.isVisible()) {
         String value = this.getValue();
         int cursorPos = this.getCursorPosition();
         int textX = this.getX();
         int textY = this.getY();
         if (!value.isEmpty()) {
            this.drawShadowed(guiGraphics, value, textX, textY, this.textColor);
         }

         int cursorX = textX + this.font.width(value.substring(0, cursorPos));
         boolean hasRoom = cursorPos < value.length() || value.length() >= this.maxLength;
         boolean cursorBlinkOn = this.isFocused() && (Util.getMillis() - this.focusedAtMillis) / 300L % 2L == 0L;
         if (cursorBlinkOn) {
            if (hasRoom) {
               guiGraphics.fill(cursorX, textY - 1, cursorX + 1, textY + 9, CURSOR_COLOR);
            } else {
               this.drawShadowed(guiGraphics, "_", cursorX, textY, this.textColor);
            }
         }

         int anchorPos = Mth.clamp(this.highlightPos, 0, value.length());
         if (anchorPos != cursorPos) {
            int anchorX = textX + this.font.width(value.substring(0, anchorPos));
            this.renderHighlightBox(guiGraphics, cursorX, textY - 1, anchorX - 1, textY + 1 + 9);
         }
      }
   }

   private void drawShadowed(GuiGraphicsExtractor guiGraphics, String text, int x, int y, int color) {
      guiGraphics.text(this.font, text, x, y + 1, SHADOW_COLOR, false);
      guiGraphics.text(this.font, text, x, y, color, false);
   }

   private void renderHighlightBox(GuiGraphicsExtractor guiGraphics, int minX, int minY, int maxX, int maxY) {
      if (minX < maxX) {
         int i = minX;
         minX = maxX;
         maxX = i;
      }

      if (minY < maxY) {
         int j = minY;
         minY = maxY;
         maxY = j;
      }

      if (maxX > this.getX() + this.width) {
         maxX = this.getX() + this.width;
      }

      if (minX > this.getX() + this.width) {
         minX = this.getX() + this.width;
      }

      guiGraphics.fill(RenderPipelines.GUI_TEXT_HIGHLIGHT, minX, minY, maxX, maxY, -16776961);
   }
}
