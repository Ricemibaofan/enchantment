package com.outline.client.render.submit.armor;

import java.util.HashSet;
import java.util.Set;
import org.joml.Matrix4f;

/**
 * 逐帧记录“属于可穿戴盔甲”的物品姿态。
 *
 * <p>原版本体流光由 {@code ItemFeatureRenderer.prepareFoilSubmit} 在延迟 feature flush 中发出，那时 {@code submit} 早已
 * 结束、拿不到 {@code ItemStack}，只能靠模型姿态矩阵判定。因此在收集阶段（stack 仍可见）登记盔甲件的姿态，之后按姿态
 * 查表：盔甲姿态受盔甲开关控制，工具开关就不会再误控展示框/手持/掉落的盔甲流光。
 */
public final class ArmorBodyGlint {
   private static final Set<Long> ARMOR_POSES = new HashSet<>();

   private ArmorBodyGlint() {
   }

   /** 登记 {@code pose} 处画的是盔甲件（收集阶段调用，此时 stack 已知）。 */
   public static void register(Matrix4f pose) {
      if (pose != null) {
         ARMOR_POSES.add(key(pose));
      }

   }

   /** {@code pose} 本帧是否被登记为盔甲件。 */
   public static boolean isArmor(Matrix4f pose) {
      return pose != null && ARMOR_POSES.contains(key(pose));
   }

   /** 清空全部姿态；每次 feature flush 调一次，避免跨帧累积。 */
   public static void clear() {
      ARMOR_POSES.clear();
   }

   /**
    * 姿态矩阵的稳定哈希。登记与查表读的是同一批 float（原版会把姿态拷贝进 submit 记录），原始位完全一致；
    * 碰撞最多影响两个姿态完全相同的物品，不会是两个不同类别。
    */
   private static long key(Matrix4f m) {
      long h = 1125899906842597L;
      h = mix(h, Float.floatToRawIntBits(m.m00()));
      h = mix(h, Float.floatToRawIntBits(m.m01()));
      h = mix(h, Float.floatToRawIntBits(m.m02()));
      h = mix(h, Float.floatToRawIntBits(m.m03()));
      h = mix(h, Float.floatToRawIntBits(m.m10()));
      h = mix(h, Float.floatToRawIntBits(m.m11()));
      h = mix(h, Float.floatToRawIntBits(m.m12()));
      h = mix(h, Float.floatToRawIntBits(m.m13()));
      h = mix(h, Float.floatToRawIntBits(m.m20()));
      h = mix(h, Float.floatToRawIntBits(m.m21()));
      h = mix(h, Float.floatToRawIntBits(m.m22()));
      h = mix(h, Float.floatToRawIntBits(m.m23()));
      h = mix(h, Float.floatToRawIntBits(m.m30()));
      h = mix(h, Float.floatToRawIntBits(m.m31()));
      h = mix(h, Float.floatToRawIntBits(m.m32()));
      h = mix(h, Float.floatToRawIntBits(m.m33()));
      return h;
   }

   private static long mix(long h, int value) {
      return h * 1000003L ^ (long)value;
   }
}
