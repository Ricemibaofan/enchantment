package com.outline.client.geometry.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.outline.client.geometry.pack3d.FaceHullBuilder;
import com.outline.client.geometry.pack3d.FaceHullBuilder.Face;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart.Polygon;
import net.minecraft.client.model.geom.ModelPart.Vertex;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 轮廓几何描绘层 · 实体模型支路：把一个 {@link Model} 的<b>真实立方体面</b>抽成 {@link Face} 列表，交给
 * {@link FaceHullBuilder} 的逐面通道。盾牌 / 三叉戟这类由 {@code SpecialModelRenderer} 直接提交实体模型、
 * 拿不到烘焙 quad 的物品，因此能跟工具用上同一套几何：每个面在自己的局部系里沿自己的法线挤出厚度，
 * 侧视、举盾、斜握时线条仍是该物品当下的剪影。
 *
 * <p>坐标一律是<b>模型像素单位</b>（与厚度同单位，即 {@code FaceHullBuilder} 里 {@code quad.position(v) * 16.0F}
 * 所在的那一档）。注意 {@code ModelPart#visit} 送来的姿态是 block 单位的（{@code translateAndRotate} 把零件偏移
 * 除以 16），而 {@code Vertex#x()} 是像素单位，两者不能直接相乘：这里先取 {@code worldX/Y/Z}（block 单位）走完
 * 姿态，再整体乘回 16，得到的才是像素单位且零件偏移没被算小 16 倍的面。
 *
 * <p>UV 原样带上、精灵传 {@code null}：实体模型的贴图不在物品图集里，逐面通道读不到 alpha 栅格，就把这个面
 * 当成剪影本身、沿它的<b>外缘</b>追边界条带（盾牌板面、三叉戟头各面描出来正是该物品当下的轮廓）。
 * 这里绝不能再退化成整面外壳：特殊模型没有烘焙 quad 可重绘本体盖回内部，整面会把描边画成一坨色块。
 *
 * <p>按模型实例缓存：这些模型（{@code ShieldModel} / {@code TridentModel}）不覆写 {@code setupAnim}、零件姿态是
 * 静态的，抽出来的面一生不变；动画与朝向全在提交那侧的 PoseStack 里，重放时用采集到的那份姿态，天然与本体同参考系。
 * 资源重载会换掉模型实例，故必须随 {@code OutlineHullBuilder#clearCache()} 一起清表。
 */
public final class ModelFaces {
   private static final Map<Model<?>, List<Face>> CACHE = new ConcurrentHashMap<>();

   private ModelFaces() {
   }

   /** 资源重载钩子调用：模型实例会换，旧条目既不可能命中又强引用旧模型，必须整体清空。 */
   public static void clearCache() {
      CACHE.clear();
   }

   /**
    * 该模型的全部立方体面，处在模型本地坐标系里（不含任何提交时的实体变换与视图变换）。
    *
    * <p>{@code texture} 为该实体模型的贴图 id（如 {@code TridentModel.TEXTURE} / {@code ShieldModel.TEXTURE}）：
    * 带上它后逐面通道就能走 {@link com.outline.client.geometry.armor.ArmorTextureAlpha} 读实体贴图 alpha，
    * 与剑 / 盔甲同构地沿每面法线追立体剪影。同一模型的贴图固定，按模型实例缓存成立。
    */
   public static List<Face> of(Model<?> model, @Nullable Identifier texture) {
      List<Face> faces = CACHE.get(model);
      if (faces == null) {
         faces = compute(model, texture);
         CACHE.put(model, faces);
      }
      return faces;
   }

   private static List<Face> compute(Model<?> model, @Nullable Identifier texture) {
      List<Face> faces = new ArrayList<>();
      // 必须传全新的 identity PoseStack，坐标才留在模型本地系；visit 自己负责父子链的 translateAndRotate，
      // 所以送进来的姿态已是该零件相对模型根的组合姿态。
      model.root().visit(new PoseStack(), (pose, partName, cubeIndex, cube) -> {
         for (Polygon polygon : cube.polygons) {
            // 与 ArmorModelThickener 同一条护栏：拿不到法向的多边形是残缺数据（第三方模型构建器可造出 null 法向），
            // 既判不出朝向也描不准，跳过。
            if (polygon.normal() != null) {
               addFace(faces, pose.pose(), polygon.vertices(), texture);
            }
         }
      });
      return faces;
   }

   private static void addFace(List<Face> faces, Matrix4f partToModel, Vertex[] vertices, @Nullable Identifier texture) {
      float[] positions = new float[12];
      float[] uvs = new float[8];

      for (int v = 0; v < 4; ++v) {
         Vertex vertex = vertices[v];
         Vector3f point = new Vector3f(vertex.worldX(), vertex.worldY(), vertex.worldZ());
         partToModel.transformPosition(point);
         positions[v * 3] = point.x() * 16.0F;
         positions[v * 3 + 1] = point.y() * 16.0F;
         positions[v * 3 + 2] = point.z() * 16.0F;
         uvs[v * 2] = vertex.u();
         uvs[v * 2 + 1] = vertex.v();
      }

      faces.add(new Face(positions, uvs, null, texture));
   }
}
