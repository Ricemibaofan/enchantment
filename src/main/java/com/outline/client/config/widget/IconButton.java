package com.outline.client.config.widget;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** 绘制模组 chroma 图标的小方块按钮（取色器入口）。 */
public final class IconButton extends Button {
   private static final Identifier CHROMA_TEXTURE = Identifier.fromNamespaceAndPath("enchantment_outline", "textures/gui/chroma.png");
   private static final int ICON_SIZE = 16;

   public IconButton(int x, int y, int size, OnPress onPress) {
      super(x, y, size, size, Component.empty(), onPress, DEFAULT_NARRATION);
   }

   @Override
   protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
      this.extractDefaultSprite(graphics);
      int iconX = this.getX() + (this.width - ICON_SIZE) / 2;
      int iconY = this.getY() + (this.height - ICON_SIZE) / 2;
      graphics.blit(RenderPipelines.GUI_TEXTURED, CHROMA_TEXTURE, iconX, iconY, 0.0F, 0.0F, ICON_SIZE, ICON_SIZE, ICON_SIZE, ICON_SIZE);
   }
}
