package com.outline.client.geometry.common;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.outline.client.render.common.color.OutlineColor;
import com.outline.client.render.common.color.OutlineColor.Feature;
import java.util.List;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** 写出构成描边的盒/壳顶点，颜色经 {@link OutlineColor} 按 {@link Feature} 解析。 */
public final class OutlineGeometry {
   public static final Identifier WHITE_TEXTURE = Identifier.fromNamespaceAndPath("enchantment_outline", "textures/white.png");

   private OutlineGeometry() {
   }

   /**
    * 经收集器的自定义几何通道提交 hull 列表，同时把精灵空间（0~16）缩放到方块空间。
    *
    * <p>颜色<b>每股 hull 只解一次</b>：颜色与姿态无关，而一批 hull 往往几十上百个，
    * 逐 hull（甚至逐面）重解就是每帧白扔几百次配置查询。
    */
   public static void submitHulls(OrderedSubmitNodeCollector collector, PoseStack poseStack, ItemStack stack, Feature feature, List<OutlineHull> hulls, RenderType type) {
      int color = OutlineColor.colorAt(feature, stack);
      // GUI 图标是固定正视图、且无本体重绘抠环：立体条带若画真实 6 面，背面/侧面投影会落进剪影内部透出来。
      // 故 GUI 统一压扁到最前表面（与平面物品同语义），只露一圈外轮廓；世界/手部路径不压扁，靠深度+本体重绘。
      boolean squash = feature == Feature.GUI;
      poseStack.pushPose();
      poseStack.scale(0.0625F, 0.0625F, 0.0625F);
      collector.submitCustomGeometry(poseStack, type, (pose, consumer) -> {
         for (OutlineHull q : hulls) {
            box(consumer, pose, color, q, squash);
         }

      });
      poseStack.popPose();
   }

   /**
    * 用已解析好的颜色画一个 hull 盒（默认不压扁，见 {@link #box(VertexConsumer, PoseStack.Pose, int, OutlineHull, boolean)}）。
    */
   public static void box(VertexConsumer consumer, PoseStack.Pose pose, int color, OutlineHull hull) {
      box(consumer, pose, color, hull, false);
   }

   /**
    * 用已解析好的颜色画一个 hull 盒。
    *
    * <p>两类深度语义：
    * <ul>
    *   <li><b>带朝向法线的立体壳条带</b>（{@code cullable}，材质包 3D / 盾牌 / 三叉戟）：画<b>完整 6 面</b>、
    *       按<b>真实 3D 深度</b>（不钳 {@code maxZ}），<b>不做任何朝向剔除</b>。环的可见性只由深度决定——
    *       世界 / 手部重放时本体深度已在场（reverse-Z {@code GEQUAL}），背面条带被深度测试自然剔掉，剪影内部再由
    *       本体重绘抠穿。这与盔甲 {@code ArmorModelThickener} 的 6 面实体壳同语义，任何角度都连续等宽。</li>
    *   <li><b>无朝向法线 / 强制压扁</b>（{@code squashToFront}，平面物品剪影、GUI 图标）：侧面 z 钳到
    *       {@code hull.maxZ()}，屏幕足迹与视角无关，不会被透视拉成近粗远细。</li>
    * </ul>
    *
    * <p>历史残留：早先 {@code cullable} 分支按"面法线是否背对相机"做整 hull 剔除（{@code VIEW_FACING_EPS}）。
    * 但 {@code OutlineQueue.emitHulls} 的注释已声明该剔除"故整段删除"——代码却没删干净。它会把斜视角下
    * 垂直于视线的面（顶面 / 侧面，法线视空间 z 恰好为 0）也删掉，导致相邻面描边断裂、边角缺一块、粗细不统一。
    */
   public static void box(VertexConsumer consumer, PoseStack.Pose pose, int color, OutlineHull hull, boolean squashToFront) {
      if (!squashToFront && hull.cullable()) {
         for (int face = 0; face < OutlineHull.FACES.length; ++face) {
            int[] f = OutlineHull.FACES[face];
            quad(consumer, pose, color,
                hull.x(f[0]), hull.y(f[0]), hull.z(f[0]),
                hull.x(f[1]), hull.y(f[1]), hull.z(f[1]),
                hull.x(f[2]), hull.y(f[2]), hull.z(f[2]),
                hull.x(f[3]), hull.y(f[3]), hull.z(f[3]));
         }
         return;
      }

      float maxZ = hull.maxZ();
      for (int face = 0; face < OutlineHull.FACES.length; ++face) {
         int[] f = OutlineHull.FACES[face];
         quad(consumer, pose, color,
             hull.x(f[0]), hull.y(f[0]), Math.min(hull.z(f[0]), maxZ),
             hull.x(f[1]), hull.y(f[1]), Math.min(hull.z(f[1]), maxZ),
             hull.x(f[2]), hull.y(f[2]), Math.min(hull.z(f[2]), maxZ),
             hull.x(f[3]), hull.y(f[3]), Math.min(hull.z(f[3]), maxZ));
      }
   }

   /** 一个面只解析一次颜色，复用给 4 个顶点（同 entityQuad）。 */
   private static void quad(VertexConsumer consumer, PoseStack.Pose pose, int color, float x1, float y1, float z1, float x2, float y2, float z2, float x3, float y3, float z3, float x4, float y4, float z4) {
      consumer.addVertex(pose, x1, y1, z1).setColor(color);
      consumer.addVertex(pose, x2, y2, z2).setColor(color);
      consumer.addVertex(pose, x3, y3, z3).setColor(color);
      consumer.addVertex(pose, x4, y4, z4).setColor(color);
   }
}