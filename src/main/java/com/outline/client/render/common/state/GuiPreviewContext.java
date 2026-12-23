package com.outline.client.render.common.state;

/** 可嵌套的标记：表示正在渲染画中画（配置界面预览）。 */
public final class GuiPreviewContext {
   private static int depth;

   private GuiPreviewContext() {
   }

   public static void push() {
      ++depth;
   }

   public static void pop() {
      if (depth > 0) {
         --depth;
      }

   }

   public static boolean isActive() {
      return depth > 0;
   }
}
