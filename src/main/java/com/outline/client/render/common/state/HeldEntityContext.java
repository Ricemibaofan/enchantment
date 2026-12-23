package com.outline.client.render.common.state;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** 当前正在渲染手持物品的 {@link LivingEntity}，用于区分本地与远程玩家。 */
public final class HeldEntityContext {
   private static LivingEntity current;
   /** 本件物品持有者的世界坐标，重放时当画家排序键用（提交期的 PoseStack 平移恒为 0，取不到远近）。 */
   private static Vec3 origin;

   private HeldEntityContext() {
   }

   public static void push(LivingEntity entity, @Nullable Vec3 worldOrigin) {
      current = entity;
      origin = worldOrigin;
   }

   public static void pop() {
      current = null;
      origin = null;
   }

   /** 当前物品持有者的世界坐标；展示框 / 掉落 / 未知上下文为 null。 */
   @Nullable
   public static Vec3 origin() {
      return origin;
   }

   public static boolean isStrictlyLocalPlayer() {
      LivingEntity holder = current;
      return holder != null && holder == Minecraft.getInstance().player;
   }

   public static int holderId() {
      LivingEntity holder = current;
      return holder == null ? -1 : holder.getId();
   }

   public static boolean isLocalPlayer() {
      LivingEntity holder = current;
      return holder == null || holder == Minecraft.getInstance().player;
   }
}
