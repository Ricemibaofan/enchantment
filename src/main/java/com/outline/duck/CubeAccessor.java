package com.outline.duck;

import java.util.Set;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.Direction;

/**
 * 读取 {@link ModelPart.Cube} 构建时使用的贴图/膨胀参数。原版只保留最终边界与多边形，
 * 所以这里在 mixin 里重新捕获这些值，用来重建一个四周都略大（加厚）的 cube 紧贴原 cube。
 */
public interface CubeAccessor {
   int enchantment_outline$u();

   int enchantment_outline$v();

   float enchantment_outline$extraX();

   float enchantment_outline$extraY();

   float enchantment_outline$extraZ();

   boolean enchantment_outline$mirror();

   float enchantment_outline$textureWidth();

   float enchantment_outline$textureHeight();

   Set<Direction> enchantment_outline$directions();
}
