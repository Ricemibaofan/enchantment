package com.outline.client.geometry.common;

/**
 * 剪影采样网格的公共换算。
 *
 * <p>物品与盔甲两条描边路径都要把“这个面跨了多少纹素”变成采样格数，护栏值必须一致：否则同一条厚度滑杆在两类
 * 模型上会得出不同的采样密度（HD 贴图下一个被降采样、另一个不降），描边细节随之不一致。
 */
public final class GeometryMath {
   /** 单个面最多采样的格数：只是防异常 UV 把 CPU 拖住的护栏，不是对某个材质包的假设。 */
   public static final int MAX_TEXELS = 256;

   private GeometryMath() {
   }

   /** 跨度为 {@code texels} 的边该切成多少格（至少 1，至多 {@link #MAX_TEXELS}）。 */
   public static int texelCount(float texels) {
      return Math.clamp((int)Math.ceil(texels - 0.001F), 1, MAX_TEXELS);
   }
}
