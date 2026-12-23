package com.outline.client.geometry.common;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** 追踪二值占据网格的边界，生成加厚后的剪影 quad。 */
public final class OutlineTracer {
   private OutlineTracer() {
   }

   /**
    * 逐边界追出薄条（角补块与边条同宽）：角向外延满一个厚度，把平面剪影的外角填成直角。
    */
   public static List<OutlineSilhouette.Quad> trace(int cols, int rows, Occupancy occupancy, float originX, float originY, float cellW, float cellH, float thickness, float inset, float z1, float z2) {
      List<OutlineSilhouette.Quad> quads = new ArrayList<>();

      for(Span span : collectSpans(cols, rows, occupancy)) {
         quads.add(spanQuad(span, originX, originY, cellW, cellH, thickness, inset, z1, z2));
      }

      addCorners(cols, rows, occupancy, originX, originY, cellW, cellH, thickness, inset, z1, z2, quads,
          (col, row) -> !solid(occupancy, cols, rows, col, row));
      return quads;
   }

   /**
    * 把二值占位栅格填成“沿剪影向外胀 thickness 的实体面”：逐行取每段连续实心区，四周各外扩 thickness。
    * 相邻行的外扩矩形会自然拼成一个连续的膨胀剪影（无需角补块）。与 {@link #trace} 只追边界不同，这里填内部，
    * 用于盔甲“整套并成一个外轮廓”：四件的填充体在空间上并成一个 blob，本体再重画盖掉内部，只剩最外圈。
    *
    * @param cornerScale 转角处横向外延的比例：某段实心的左右两端若正处在剪影转角（该列上/下相邻为空），
    *                    横向只外扩 {@code thickness*cornerScale}（而非满 thickness），把立方体角上“相邻两面各胀
    *                    满 offset 叠出向外的小台阶”削平——与 {@link #trace} 的 cornerScale 同理，消除每个角上的超出。
    */
   public static List<OutlineSilhouette.Quad> fill(int cols, int rows, Occupancy occupancy, float originX, float originY, float cellW, float cellH, float thickness, float z1, float z2, float cornerScale) {
      List<OutlineSilhouette.Quad> quads = new ArrayList<>();
      float cornerExt = thickness * cornerScale;
      // 逐行取连续实心段并四周外胀；不做任何形态学平滑——袖口凹凸就是盔甲自己的形状，补平会让轮廓凸到袖子外面。
      for (int row = 0; row < rows; ++row) {
         int col = 0;
         while (col < cols) {
            if (solid(occupancy, cols, rows, col, row)) {
               int start = col;
               while (col < cols && solid(occupancy, cols, rows, col, row)) {
                  ++col;
               }
               int end = col - 1;
               float x1 = originX + (float)start * cellW - (isCorner(occupancy, cols, rows, start, row) ? cornerExt : thickness);
               float x2 = originX + (float)col * cellW + (isCorner(occupancy, cols, rows, end, row) ? cornerExt : thickness);
               float y1 = originY + (float)row * cellH - thickness;
               float y2 = originY + (float)(row + 1) * cellH + thickness;
               quads.add(new OutlineSilhouette.Quad(x1, y1, x2, y2, z1, z2));
            } else {
               ++col;
            }
         }
      }
      return quads;
   }

   /** 该列在这一行是否处在剪影转角：其正上或正下为空即为转角（含越界，{@link #solid} 对越界返回 false）。 */
   private static boolean isCorner(Occupancy occupancy, int cols, int rows, int col, int row) {
      return !solid(occupancy, cols, rows, col, row + 1) || !solid(occupancy, cols, rows, col, row - 1);
   }

   /**
    * 只追“外轮廓”：先把与栅格边界连通的空格泛洪标记为“外部”，再只在“实心→外部空”的边上生成薄条。
    * 与 {@link #trace} 的区别：{@code trace} 对任何实心↔空相邻都出条，于是贴图里被包住的透明洞（如马鞍、马铠
    * 那类带镂空的盔甲）也会被描一圈内线，看起来“线条太乱”；本方法把洞（不连边界的空）排除，只留最外圈。
    * 又因不填充内部（不像 {@link #fill} 会把 offset 胀进洞里糊成实心 blob），所以天然贴合、不偏移、不填实。
    */
   public static List<OutlineSilhouette.Quad> traceOuter(int cols, int rows, Occupancy occupancy, float originX, float originY, float cellW, float cellH, float thickness, float inset, float z1, float z2, float cornerScale) {
      return traceOuter(cols, rows, occupancy, originX, originY, cellW, cellH, thickness, inset, z1, z2, z2, cornerScale);
   }

   /**
    * 角补块（四角填缝小方块）的前端 z 单独指定为 {@code cornerZ2}，不跟随边条的 {@code z2}。
    * 3D 多面模型（图腾等）凸角处，相邻三面各自的角补块若都沿法线外凸到 {@code z2=+thickness}，
    * 会在凸角叠出一个 {@code thickness³} 的立方凸起（斜视角看就是"边角突出、不是直角"）；把角补块
    * 前端钳在面表面（{@code cornerZ2=0}，仅贴面、不向前凸），凸角处三个角补块的最外点退化为三点
    * 构成的 miter 斜面端帽，边条仍保持 {@code z2=+thickness} 的厚度 —— 斜视角连续可见、凸角丝滑不突出。
    */
   public static List<OutlineSilhouette.Quad> traceOuter(int cols, int rows, Occupancy occupancy, float originX, float originY, float cellW, float cellH, float thickness, float inset, float z1, float z2, float cornerZ2, float cornerScale) {
      boolean[][] solid = new boolean[cols][rows];
      for (int row = 0; row < rows; ++row) {
         for (int col = 0; col < cols; ++col) {
            solid[col][row] = occupancy.solid(col, row);
         }
      }
      boolean[][] exterior = new boolean[cols][rows];
      ArrayDeque<int[]> queue = new ArrayDeque<>();
      for (int col = 0; col < cols; ++col) {
         seedExterior(solid, exterior, queue, cols, rows, col, 0);
         seedExterior(solid, exterior, queue, cols, rows, col, rows - 1);
      }
      for (int row = 0; row < rows; ++row) {
         seedExterior(solid, exterior, queue, cols, rows, 0, row);
         seedExterior(solid, exterior, queue, cols, rows, cols - 1, row);
      }
      while (!queue.isEmpty()) {
         int[] cell = queue.poll();
         int col = cell[0];
         int row = cell[1];
         seedExterior(solid, exterior, queue, cols, rows, col + 1, row);
         seedExterior(solid, exterior, queue, cols, rows, col - 1, row);
         seedExterior(solid, exterior, queue, cols, rows, col, row + 1);
         seedExterior(solid, exterior, queue, cols, rows, col, row - 1);
      }

      SpanBuilder builder = new SpanBuilder(cols, rows);
      for (int row = 0; row < rows; ++row) {
         for (int col = 0; col < cols; ++col) {
            if (!solid[col][row]) {
               continue;
            }
            if (isEmptyExterior(solid, exterior, cols, rows, col, row + 1)) {
               builder.add(Facing.UP, col, row);
            }
            if (isEmptyExterior(solid, exterior, cols, rows, col, row - 1)) {
               builder.add(Facing.DOWN, col, row);
            }
            if (isEmptyExterior(solid, exterior, cols, rows, col - 1, row)) {
               builder.add(Facing.LEFT, row, col);
            }
            if (isEmptyExterior(solid, exterior, cols, rows, col + 1, row)) {
               builder.add(Facing.RIGHT, row, col);
            }
         }
      }

      List<OutlineSilhouette.Quad> quads = new ArrayList<>();
      for (Span span : builder.spans) {
         quads.add(spanQuad(span, originX, originY, cellW, cellH, thickness, inset, z1, z2));
      }
      if (cornerScale > 0.0F) {
         addCorners(cols, rows, occupancy, originX, originY, cellW, cellH, thickness * cornerScale, inset, z1, cornerZ2, quads,
             (col, row) -> isEmptyExterior(solid, exterior, cols, rows, col, row));
      }
      return quads;
   }

   private static void seedExterior(boolean[][] solid, boolean[][] exterior, ArrayDeque<int[]> queue, int cols, int rows, int col, int row) {
      if (col >= 0 && row >= 0 && col < cols && row < rows && !solid[col][row] && !exterior[col][row]) {
         exterior[col][row] = true;
         queue.add(new int[]{col, row});
      }
   }

   /** 越界视为外部（实心贴到栅格边缘即为外轮廓）；界内则须是“被泛洪标记为外部”的空格才算外边界。 */
   private static boolean isEmptyExterior(boolean[][] solid, boolean[][] exterior, int cols, int rows, int col, int row) {
      if (col < 0 || row < 0 || col >= cols || row >= rows) {
         return true;
      }
      return !solid[col][row] && exterior[col][row];
   }

   private static List<Span> collectSpans(int cols, int rows, Occupancy occupancy) {
      SpanBuilder builder = new SpanBuilder(cols, rows);

      for(int row = 0; row < rows; ++row) {
         for(int col = 0; col < cols; ++col) {
            if (solid(occupancy, cols, rows, col, row)) {
               if (!solid(occupancy, cols, rows, col, row + 1)) {
                  builder.add(Facing.UP, col, row);
               }

               if (!solid(occupancy, cols, rows, col, row - 1)) {
                  builder.add(Facing.DOWN, col, row);
               }

               if (!solid(occupancy, cols, rows, col - 1, row)) {
                  builder.add(Facing.LEFT, row, col);
               }

               if (!solid(occupancy, cols, rows, col + 1, row)) {
                  builder.add(Facing.RIGHT, row, col);
               }
            }
         }
      }

      return builder.spans;
   }

   /**
    * 边界段累加器：把同一朝向、同一行（列）上连续的正交边界并成一条长条。
    *
    * <p>能只记“最后一条”是因为两个调用方都按行主序扫描：同一 (朝向, 轴) 上送来的 pos 严格递增，所以要能续长的
    * 只可能是该轴上最后一条段。早先的版本每次回扫<b>全部</b>已生成段，段数随边界长度增长，HD 贴图单面动辄上万段，
    * 于是趋近平方级；现在换成按 (朝向, 轴) 直接索引，单次代价是常数。
    */
   private static final class SpanBuilder {
      final List<Span> spans = new ArrayList<>();
      private final Span[][] last;

      SpanBuilder(int cols, int rows) {
         // 横向段的轴是行号、纵向段的轴是列号，统一开够 max(cols, rows) 就不必分两套尺寸。
         this.last = new Span[Facing.values().length][Math.max(cols, rows)];
      }

      void add(Facing facing, int pos, int anchor) {
         Span previous = this.last[facing.ordinal()][anchor];
         if (previous != null && pos == previous.max + 1) {
            previous.max = pos;
         } else {
            Span span = new Span(facing, pos, anchor);
            this.last[facing.ordinal()][anchor] = span;
            this.spans.add(span);
         }
      }
   }

   private static OutlineSilhouette.Quad spanQuad(Span span, float originX, float originY, float cellW, float cellH, float thickness, float inset, float z1, float z2) {
      if (span.facing.isHorizontal()) {
         float x1 = originX + (float)span.min * cellW;
         float x2 = originX + (float)(span.max + 1) * cellW;
         if (span.facing == Facing.UP) {
            float y = originY + (float)(span.anchor + 1) * cellH;
            return new OutlineSilhouette.Quad(x1, y - inset, x2, y + thickness, z1, z2);
         } else {
            float y = originY + (float)span.anchor * cellH;
            return new OutlineSilhouette.Quad(x1, y - thickness, x2, y + inset, z1, z2);
         }
      } else {
         float y1 = originY + (float)span.min * cellH;
         float y2 = originY + (float)(span.max + 1) * cellH;
         if (span.facing == Facing.LEFT) {
            float x = originX + (float)span.anchor * cellW;
            return new OutlineSilhouette.Quad(x - thickness, y1, x + inset, y2, z1, z2);
         } else {
            float x = originX + (float)(span.anchor + 1) * cellW;
            return new OutlineSilhouette.Quad(x - inset, y1, x + thickness, y2, z1, z2);
         }
      }
   }

   private static void addCorners(int cols, int rows, Occupancy occupancy, float originX, float originY, float cellW, float cellH, float reach, float inset, float z1, float z2, List<OutlineSilhouette.Quad> quads, EmptyTest empty) {
      for(int row = 0; row < rows; ++row) {
         for(int col = 0; col < cols; ++col) {
            if (!solid(occupancy, cols, rows, col, row)) {
               continue;
            }

            boolean up = empty.isEmpty(col, row + 1);
            boolean down = empty.isEmpty(col, row - 1);
            boolean left = empty.isEmpty(col - 1, row);
            boolean right = empty.isEmpty(col + 1, row);
            float lx = originX + (float)col * cellW;
            float rx = lx + cellW;
            float by = originY + (float)row * cellH;
            float ty = by + cellH;
            if (up && right) {
               quads.add(new OutlineSilhouette.Quad(rx - inset, ty - inset, rx + reach, ty + reach, z1, z2));
            }

            if (up && left) {
               quads.add(new OutlineSilhouette.Quad(lx - reach, ty - inset, lx + inset, ty + reach, z1, z2));
            }

            if (down && right) {
               quads.add(new OutlineSilhouette.Quad(rx - inset, by - reach, rx + reach, by + inset, z1, z2));
            }

            if (down && left) {
               quads.add(new OutlineSilhouette.Quad(lx - reach, by - reach, lx + inset, by + inset, z1, z2));
            }
         }
      }
   }

   /** 角补块所看的“空”：逐面追剪影时是“任何空格”，追外轮廓时则只认“与边界连通的空格”。 */
   @FunctionalInterface
   private interface EmptyTest {
      boolean isEmpty(int col, int row);
   }

   private static boolean solid(Occupancy occupancy, int cols, int rows, int col, int row) {
      return col >= 0 && row >= 0 && col < cols && row < rows && occupancy.solid(col, row);
   }

   private enum Facing {
      UP,
      DOWN,
      LEFT,
      RIGHT;

      boolean isHorizontal() {
         return this == UP || this == DOWN;
      }
   }

   private static final class Span {
      final Facing facing;
      final int anchor;
      final int min;
      int max;

      Span(Facing facing, int pos, int anchor) {
         this.facing = facing;
         this.anchor = anchor;
         this.min = pos;
         this.max = pos;
      }
   }

   @FunctionalInterface
   public interface Occupancy {
      boolean solid(int col, int row);
   }
}