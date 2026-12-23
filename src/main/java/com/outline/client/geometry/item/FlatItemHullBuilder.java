package com.outline.client.geometry.item;

import com.outline.client.geometry.common.OutlineHull;
import com.outline.client.geometry.common.OutlineSilhouette;
import java.util.List;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;

/**
 * 轮廓几何描绘层 · 其他物品支路：平面物品（原版 {@code item/generated} 那一类薄贴图）的<b>像素剪影</b>描边。
 *
 * <p>沿贴图 alpha 追出外轮廓，再按厚度胀成环带；立体模型与材质包 3D 化物品不走这里
 * （见 {@link com.outline.client.geometry.pack3d.FaceHullBuilder}）。
 *
 * <p>本层只产线条几何（{@link OutlineHull} 列表），不碰任何 GL 状态。
 */
public final class FlatItemHullBuilder {
   private FlatItemHullBuilder() {
   }

   public static List<OutlineHull> build(List<BakedQuad> quads, float thickness) {
      TextureAtlasSprite sprite = ((BakedQuad)quads.get(0)).materialInfo().sprite();
      return OutlineSilhouette.toHulls(OutlineSilhouette.build(sprite.contents(), thickness));
   }
}
