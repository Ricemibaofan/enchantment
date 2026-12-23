package com.outline.client.geometry.common;

/**
 * 8 角点轴对齐盒子（一块加厚后的剪影单元），是描边几何的基本构成单位。
 *
 * <p>{@code normalX/Y/Z} 是该条带所属<b>立方体面的外向法线</b>（模型本地系，单位长）。
 * 立体模型（三叉戟那种）逐面描边时带上它，渲染层 {@code OutlineGeometry#box} 便可在<b>朝向当前视线</b>时
 * 才画这条带——随视角转动只显当下那一面的剪影，背面/掠射面的线头不出现。为 {@code 0} 表示该条带
 * <b>不做朝向剔除</b>（平面物品的整圈剪影、盾牌那种平板外框：它们本就与视角无关，剔了反而缺失）。
 */
public record OutlineHull(float[] corners, float normalX, float normalY, float normalZ) {
   public static final int[][] FACES = new int[][]{{0, 1, 2, 3}, {4, 5, 6, 7}, {0, 1, 5, 4}, {1, 2, 6, 5}, {2, 3, 7, 6}, {3, 0, 4, 7}};

   public OutlineHull {
      if (corners.length != 24) {
         throw new IllegalArgumentException("a hull needs 8 corners, got " + corners.length / 3);
      }
   }

   /** 不带朝向法线的 hull（与视角无关的整圈剪影）：永不被朝向剔除。 */
   public OutlineHull(float[] corners) {
      this(corners, 0.0F, 0.0F, 0.0F);
   }

   /** 法线非零 <=> 这条带要参与朝向剔除。 */
   public boolean cullable() {
      return this.normalX != 0.0F || this.normalY != 0.0F || this.normalZ != 0.0F;
   }

   public static OutlineHull ofBox(float x1, float y1, float z1, float x2, float y2, float z2) {
      return new OutlineHull(new float[]{x1, y1, z1, x2, y1, z1, x2, y2, z1, x1, y2, z1, x1, y1, z2, x2, y1, z2, x2, y2, z2, x1, y2, z2});
   }

   public static OutlineHull ofBox(OutlineSilhouette.Quad quad) {
      return ofBox(quad.x1(), quad.y1(), quad.z1(), quad.x2(), quad.y2(), quad.z2());
   }

   public float x(int corner) {
      return this.corners[corner * 3];
   }

   public float y(int corner) {
      return this.corners[corner * 3 + 1];
   }

   public float z(int corner) {
      return this.corners[corner * 3 + 2];
   }

   /** 最靠近观察者一侧的 z（相机空间取大值为近）：重放时把盒钳到此平面，使描边足迹与视角无关。 */
   public float maxZ() {
      float result = this.corners[2];

      for(int corner = 1; corner < 8; ++corner) {
         result = Math.max(result, this.corners[corner * 3 + 2]);
      }

      return result;
   }
}
