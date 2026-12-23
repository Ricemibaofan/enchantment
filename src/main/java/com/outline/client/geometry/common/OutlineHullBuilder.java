package com.outline.client.geometry.common;

import com.outline.client.geometry.item.FlatItemHullBuilder;
import com.outline.client.geometry.model.ModelFaces;
import com.outline.client.geometry.pack3d.FaceHullBuilder;
import java.util.List;
import net.minecraft.client.model.Model;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * 轮廓几何描绘层的统一入口：把一批烘焙 quad 变成描边环带（{@link OutlineHull} 列表），并按模型形态分流到子层。
 *
 * <ul>
 *   <li>平面物品 → {@link FlatItemHullBuilder}（贴图 alpha 像素剪影）；</li>
 *   <li>立体物品、以及材质包把原本 2D 物品换成 3D 的那一类 → {@link FaceHullBuilder}（逐面、按纹素精度描边）。</li>
 *   <li>由实体模型直接提交、拿不到烘焙 quad 的物品（盾牌 / 三叉戟）→ {@link ModelFaces} 抽真实立方体面，
 *       再进同一条 {@link FaceHullBuilder} 逐面通道。</li>
 * </ul>
 *
 * <p>本层<b>只描绘线条几何</b>：不读也不改任何 GL 状态、不知道光影与第几人称。谁在什么时机、用哪套矩阵把这些
 * 环带画到屏幕上，全部由渲染层（{@code com.outline.client.render}）决定——这条边界是本模组不出现光影兼容 bug 的前提。
 */
public final class OutlineHullBuilder {
   /** 平面物品的判定窗口：原版平面贴图的所有顶点都落在 z=8 附近这一薄板内。 */
   private static final float FLAT_SLAB_MIN_Z = 7.499F;
   private static final float FLAT_SLAB_MAX_Z = 8.501F;

   private OutlineHullBuilder() {
   }

   /** 厚度滑杆改动或资源重载时清空各条支路的几何缓存。 */
   public static void clearCache() {
      FaceHullBuilder.clearCache();
      ModelFaces.clearCache();
   }

   /**
    * 这批 quad 是不是平面物品（贴图剪影）。
    *
    * <p>直接读 quad 顶点、不先建 {@code Face} 列表：这个方法在<b>每帧每次物品提交</b>都会跑一遍（缓存命中前就要判），
    * 早先它顺手把每个面的 {@code float[12]}/{@code float[8]} 都拷了一份，纯粹为了取 z 范围，白扔一批垃圾；
    * 未命中时子层还会再建一次同样的面。
    */
   private static boolean isFlat(List<BakedQuad> quads) {
      float minZ = Float.MAX_VALUE;
      float maxZ = -Float.MAX_VALUE;

      for (BakedQuad quad : quads) {
         for (int v = 0; v < 4; ++v) {
            float z = quad.position(v).z() * 16.0F;
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
         }
      }

      return quads.isEmpty() || minZ >= FLAT_SLAB_MIN_Z && maxZ <= FLAT_SLAB_MAX_Z;
   }

   /**
    * 所有 hull 描边共用的平面/立体分发。颜色层都从这里过。
    *
    * <p>入参 quad 列表为空时直接返回空表：调用方（提交钩子）已先判过 {@code quads.isEmpty()}，这里只是把
    * 「平面支路要取第 0 张图」的前提写在同一处，免得以后从别处调进来踩空。
    */
   public static List<OutlineHull> buildFromQuads(List<BakedQuad> quads, float thickness) {
      if (quads.isEmpty()) {
         return List.of();
      }
      boolean flat = isFlat(quads);
      return flat ? FlatItemHullBuilder.build(quads, thickness) : FaceHullBuilder.build(quads, thickness);
   }

   /**
    * 与 {@link #buildFromQuads} 并列的另一条入口：几何来自实体模型的立方体面而不是烘焙 quad，用于
    * {@code SpecialModelRenderer} 那一批（盾牌 / 三叉戟）。进来就走同一条逐面通道，不再有第二条描边实现。
    *
    * <p>这里不做平面/立体分发：模型立方体面天生是立体几何，平面支路（贴图剪影）只适用于带图集的 quad。
    */
   public static List<OutlineHull> buildFromModel(Model<?> model, @Nullable Identifier texture, float thickness) {
      return FaceHullBuilder.buildFromFaces(ModelFaces.of(model, texture), thickness);
   }
}