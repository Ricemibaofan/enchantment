package com.outline.client.render.common.state;

import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** 单次提交的上下文：正在渲染的物品堆叠与展示上下文、手部阶段。 */
public final class CurrentItemContext {
   private static ItemStack stack;
   private static ItemDisplayContext context;
   private static boolean handPhase;

   private CurrentItemContext() {
   }

   public static void setHandPhase(boolean value) {
      handPhase = value;
   }

   public static boolean handPhase() {
      return handPhase;
   }

   public static void set(ItemStack s, ItemDisplayContext c) {
      stack = s;
      context = c;
   }

   public static void clear() {
      stack = ItemStack.EMPTY;
      context = ItemDisplayContext.NONE;
   }

   public static ItemStack stack() {
      return stack;
   }

   public static ItemDisplayContext context() {
      return context;
   }

   static {
      stack = ItemStack.EMPTY;
      context = ItemDisplayContext.NONE;
   }
}
