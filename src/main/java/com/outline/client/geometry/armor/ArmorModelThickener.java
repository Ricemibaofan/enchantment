package com.outline.client.geometry.armor;

import com.mojang.blaze3d.vertex.PoseStack;
import com.outline.client.geometry.common.GeometryMath;
import com.outline.client.geometry.common.OutlineSilhouette;
import com.outline.client.geometry.common.OutlineTracer;
import com.outline.duck.CubeAccessor;
import com.outline.duck.ModelPartAccessor;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Function;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.ModelPart.Cube;
import net.minecraft.client.model.geom.ModelPart.Polygon;
import net.minecraft.client.model.geom.ModelPart.Vertex;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * 把盔甲模型变成描边几何：<b>逐面按贴图 alpha 追出剪影边界，沿边界生成薄条</b>，而不是把面平移复制。
 * 与物品/GUI 轮廓走的是同一套 {@link OutlineTracer}，所以描边宽度直接等于厚度滑杆的值，角上有补块、不会断开。
 *
 * <p>为什么不再用"平移副本 + 遮罩纹理"。那套做法的 rim 全靠"本体不透明的纹素被平移推进取景框"间接产生：贴图自带
 * 透明区（脸部开口、部件内缘）的边缘上，究竟有没有纹素被推进来取决于平移量与纹素格的相对位置，实测就是推不出来
 * ——玩家头盔脸上那一圈轮廓始终缺失（盔甲架没有独立皮肤层，才看起来正常）。追剪影是把边界<em>显式建成几何</em>，
 * 开口那一圈的内边缘本来就在边界集合里，一定会被画出来。顺带省掉遮罩纹理（薄条自己就是形状，不需要逐纹素裁剪，
 * 绑纯白即可）与整套"把位移钉回屏幕平面"的视线换算。
 *
 * <p>面是轴对齐的，薄条在面局部坐标里是轴对齐矩形、沿法线挤出，所以每条都能精确表示成一个 {@link Cube}，
 * 继续走实体提交通道（时序与抠环见 {@link ArmorOutlineRenderer}）。
 *
 * <p>重建出来的是一棵深拷贝，并把每个零件<b>当前</b>姿态烘进几何里；{@link SnapshotModel} 的 {@code setupAnim}
 * 是空实现。这是故意的：收集器在 flush 时会用渲染状态重新摆姿势，那会把手工拷出来的树打回原形；而提交瞬间盔甲层
 * 已经应用过动画，烘进几何正好与它包的主体对齐。
 */
public final class ArmorModelThickener {
   /**
    * 薄条往剪影内侧吃进去的宽度（模型像素）。OUTER 模式下 traceOuter 生成的薄条横跨 alpha 边界：
    * 向内 INSET + 向外 offset → 薄条一半落进本体 alpha 区域 → 本体重画 alpha cutout 把那半盖掉 → 轮廓缺失！
    * 改 0.0F → 薄条完全在本体外部 → 本体重画碰不到 → 完整轮廓保留。
    * FILL 模式的 fill() 根本没有 inset 参数（整块外胀），OUTER 必须对齐。
    */
   private static final float INSET = 0.0F;
   /** 薄条沿法线挤出的深度（模型像素）：只为让描边有实体表面（光影要能从深度重建），不影响屏幕上的宽度。 */
   private static final float DEPTH_EXTENT = 0.0625F;
   /**
    * 转角处描边外延比例。立方体每个转角上，相邻两个面各自胀出满 offset 会错位叠出向外的小台阶（“超出”）。
    * 现与玩家人形 {@code FILL} 完全对齐取 1.0：转角那格的横向外扩不砍半，外轮廓 = 剪影沿四向均匀胀 offset 的并集边界，
    * 得到<b>棱角分明的直角</b>、整圈等宽连续（消除旧值 0.5 造成的“转角缺一块→显圆滑”）。traceOuter（逐面外轮廓：三叉戟/盾牌/马铠狼铠）
    * 与 fill（填充并集：玩家盔甲）共用此值 → 所有轮廓的边角风格统一。
    */
   private static final float CORNER_SCALE = 1.0F;
   /**
    * 立体化：描边薄条保留立方体所有 6 个面（而非只留朝外的一个面），于是转角/边缘有可见的“侧壁”：
    * 某个面转到正对/侧对时，它的薄条不再因退化成一条线而消失，轮廓在任何角度都在（除非真被遮挡），读起来是立体框。
    */
   private static final Set<Direction> ALL_SIDES = EnumSet.allOf(Direction.class);
   private static final ThreadLocal<PoseStack> POSE_SCRATCH = ThreadLocal.withInitial(PoseStack::new);

   /**
    * 描边几何缓存：{@code (原始零件, 厚度, 贴图, 剪影模式, 深度补层) → 该零件局部空间的一串描边 Cube}。
    *
    * <p>为什么能缓存：{@link #computeOutlineCubes} 全程只用零件<b>局部坐标</b>（{@code barCube} 不碰 {@code partToEye}/姿态），
    * 生成结果与实体远近、动画帧无关。厚度的原始值来自整数滑杆百分比（最多 ~101 档），故 {@code offsetMillis=round(offset*1000)}
    * 足以唯一标识且稳定命中，不会击穿缓存。
    *
    * <p>为什么共享安全：{@link Cube} 是静态数据，姿态存在 {@link ModelPart} 的 x/y/rot 字段、由 {@code compile()} 在 flush 时才烘进顶点；
    * 所以我们只缓存 Cube 列表、每帧仍<b>新建 ModelPart 树</b>（见 {@link #thickenPart}），多个实体的同套盔甲不会共享可变姿态对象——
    * 这正是历史“跨实体重叠消失/漂浮方框”那类姿态争用 bug 的规避点。资源重载时原始零件引用会变，必须 {@link #clearCache()} 清空。
    */
   private static final Map<GeomKey, List<Cube>> GEOM_CACHE = new ConcurrentHashMap<>();

   /** 资源重载钩子调用：原始 ModelPart 引用与贴图都会换，旧缓存项既不可能命中又会强引用旧对象，必须整体清空。 */
   public static void clearCache() {
      GEOM_CACHE.clear();
   }

   /** 缓存键：字段均为不可变值或身份语义（{@link ModelPart} 不覆写 equals，按引用比较）。 */
   private record GeomKey(ModelPart part, int offsetMillis, Identifier texture, Silhouette silhouette, boolean recessDepth) {
   }

   /** 描边剪影算法：{@link #FILL} 沿剪影填成向外胀的实体面（人形，靠本体重画抠环）；{@link #OUTER} 只追最外轮廓（排除贴图里的镂空洞）。 */
   public enum Silhouette {
      FILL,
      OUTER
   }

   private ArmorModelThickener() {
   }

   /**
    * @param texture      本次要描的盔甲贴图，alpha 栅格从它读出来（决定剪影边界在哪）
    * @param modelToEye 本次提交用的 model→eye 矩阵（与本体同一份 PoseStack 栈顶，已经含实体变换与 1/16 缩放）：
    *                   也是帧末重放薄条时用的矩阵
    * @param skipPart 命中的零件只丢弃<b>自身</b>的描边几何、子零件仍继续递归（按零件 key 判断）。狼铠用它排除
    *                     已被 CEM 头取代的原版 {@code real_head}（两套头同时描会叠出两圈错位线）以及口鼻/眼睛这类
    *                     贴在脸上的细节盒；耳朵与鬃毛不命中，照旧描边。其余佩戴者（玩家头盔要描、马不受影响）传
    *                     {@code name -> false}。
    */
   public static Model<Object> thicken(Model<?> original, Function<Identifier, RenderType> renderType, float offset, Identifier texture, Matrix4f modelToEye, Silhouette silhouette, Predicate<String> skipPart, boolean recessDepth) {
      // 乘上根零件自己的姿态：实体通道靠模型遍历自动应用它，而帧末重放薄条不走遍历，必须自己乘进去。
      Matrix4f rootToEye = new Matrix4f(modelToEye).mul(partToLocal(original.root()));
      // 记录“克隆零件 ← 原始零件”的配对，供 SnapshotModel 在 flush 时把原始模型（此刻正被收集器按渲染状态摆好、
      // 也就是画在实体身上的那份盔甲）的实时姿态拷进克隆体。这样描边壳与本体用的是同一帧、同一姿态，绝不因
      // 采集瞬间与 flush 之间姿态被重算/被别的佩戴层改动而错位——马铠这类四足实体尤其需要（见下方 SnapshotModel）。
      List<PoseLink> poseLinks = new ArrayList<>();
      ModelPart root = thickenPart(original.root(), "", offset, texture, rootToEye, silhouette, skipPart, poseLinks, recessDepth);
      return new SnapshotModel(root, renderType, poseLinks);
   }

   /**
    * 只描单个零件（含其子零件），供逐件提交盔甲的渲染器使用——例如 Punchy 的第一人称手臂，它自己按零件提交。
    * 不接收零件名：逐件路径拿到的零件由第三方渲染器递过来，名字未必是原版的，而描边几何也不关心名字。
    *
    * <p>剪影模式与第三人称保持同一套：{@link Silhouette#FILL} 填充体 + 随后那次本体绘制抠环。
    * 逐件路径的本体由调用方（Punchy）在本方法之后用同一个 order 收集器提交，天然满足“先壳后本体”的抠环顺序。
    * 逐件路径的原始零件由第三方渲染器持有，flush 时未必还在同一姿态，故这里不接 flush 拷贝（poseLinks 传 null）。
    */
   public static Model<Object> thickenPartToModel(ModelPart part, Function<Identifier, RenderType> renderType, float offset, Identifier texture, Matrix4f modelToEye, boolean recessDepth, Silhouette silhouette) {
      Matrix4f rootToEye = new Matrix4f(modelToEye).mul(partToLocal(part));
      return new SnapshotModel(thickenPart(part, "", offset, texture, rootToEye, silhouette, name -> false, null, recessDepth), renderType, null);
   }

   /**
    * @param partToEye 本零件局部空间→眼睛空间的矩阵；视线方向必须逐零件换算（头盔跟随俯仰、手臂跟随摆动）
    */
   private static ModelPart thickenPart(ModelPart original, String partName, float offset, Identifier texture, Matrix4f partToEye, Silhouette silhouette, Predicate<String> skipPart, @Nullable List<PoseLink> poseLinks, boolean recessDepth) {
      ModelPartAccessor accessor = (ModelPartAccessor) (Object) original;
      // 逐面 alpha 追踪是盔甲描边最贵的一步，且其结果与姿态/矩阵无关，故按几何键缓存整份 Cube 列表；
      // 命中即复用（跳过全部 trace），未命中才 computeOutlineCubes。下方的 ModelPart 树仍每帧新建以隔离各实体实时姿态。
      // 命中跳过判据（狼的原版头/口鼻/眼睛）只丢弃该零件<b>自身</b>的描边几何，子零件照常递归：EMF_head2 内部是脸，
      // 但它挂着要描的耳朵（EMF_left_ear / right_ear）；原版 real_head 无子零件，跳过后自然整只不描。
      // 另加一道与材质包无关的硬条件：零件本身没被画出来（visible=false / skipDraw）就不产生描边——
      // CEM/模型包常把被替换的原版零件留在树里只是不再绘制，照描会在模型外多出一圈“幽灵轮廓”。
      boolean drawn = original.visible && !original.skipDraw;
      List<Cube> outlineCubes = !drawn || skipPart.test(partName)
          ? List.of()
          : GEOM_CACHE.computeIfAbsent(
              new GeomKey(original, Math.round(offset * 1000.0F), texture, silhouette, recessDepth),
              key -> computeOutlineCubes(key.part(), offset, texture, silhouette, recessDepth));

      Map<String, ModelPart> newChildren = new HashMap<>();
      for (Map.Entry<String, ModelPart> entry : accessor.enchantment_outline$children().entrySet()) {
         // 子零件即使自身几何被跳过也必须继续递归：EMF_head2 下面挂着要描的耳朵。
         newChildren.put(entry.getKey(), thickenPart(entry.getValue(), entry.getKey(), offset, texture,
             new Matrix4f(partToEye).mul(partToLocal(entry.getValue())), silhouette, skipPart, poseLinks, recessDepth));
      }

      ModelPart outlinePart = new ModelPart(outlineCubes, newChildren);
      outlinePart.setInitialPose(original.getInitialPose());
      // 先把零件当前姿态烘进几何作为兵底（万一未接上 flush 拷贝、或第一人称逐件路径）；接了 flush 拷贝时会在
      // SnapshotModel#setupAnim 里被原始零件的实时姿态覆盖。
      outlinePart.loadPose(new PartPose(
          original.x, original.y, original.z,
          original.xRot, original.yRot, original.zRot,
          original.xScale, original.yScale, original.zScale));
      if (poseLinks != null) {
         poseLinks.add(new PoseLink(outlinePart, original));
      }
      return outlinePart;
   }

   /**
    * 逐面追 alpha 剪影、生成该零件局部空间的全部描边 Cube。<b>纯函数</b>（只读 {@code original} 的私有 cubes/贴图参数 + 入参），
    * 不含任何姿态/矩阵，故结果可安全缓存并被多实体共享（见 {@link #GEOM_CACHE}）。返回的列表一旦存入缓存即视为只读。
    *
    * <p>这里对零件类型<b>零特例</b>：头/身/手臂/腿、马铠狼铠这类四足零件、CEM/EMF 换过的自定义盒、任何材质包与任意
    * 贴图尺寸，走的都是同一句“面→alpha 栅格→剪影”。袖口不需要特例：描边就是<b>画出来的那部分</b>的剪影，而盔甲本体
    * 走 cutout，袖口以下在贴图上是透明的、根本不会被画出来，alpha 自然把边界停在袖口。历史上那个“按零件名沿 Y 截断
    * cube”的分支是“平移副本 + 遮罩纹理”时代的遗产（那时不读 alpha），在现管线下只会帮倒忙：截短了就把真袖子的描边
    * 切掉（下界合金袖口内的空白），留长了就在袖口处造出一个不属于盔甲的假端面（钻石袖口外的凸块）。
    */
   private static List<Cube> computeOutlineCubes(ModelPart original, float offset, Identifier texture, Silhouette silhouette, boolean recessDepth) {
      ModelPartAccessor accessor = (ModelPartAccessor) (Object) original;
      List<Cube> outlineCubes = new ArrayList<>();
      for (Cube cube : accessor.enchantment_outline$cubes()) {
         for (Polygon polygon : cube.polygons) {
            // 薄条靠法线沿面外挤出，没方向就定不了体；除此之外不对面的朝向做任何假设。
            if (polygon.normal() == null) {
               continue;
            }
            outlineFace(cube, polygon, offset, texture, silhouette, outlineCubes, recessDepth);
         }
      }
      return outlineCubes;
   }

   /**
    * 一个面 → 若干条沿 alpha 边界的薄条。
    *
    * <p>顶点序约定与原版 {@code compile} 一致：v0 是原点，v1 沿 u 方向、v3 沿 v 方向。u/v 是归一化到整张贴图的
    * 坐标，乘贴图尺寸就是纹素数，于是面的纹素格直接喂给 {@link OutlineTracer}；薄条在面局部坐标里算出来，再按
    * 面的两条边向量与法线映回模型坐标（三个轴都是模型坐标轴，所以映射后的 AABB 就是薄条本身，不外包）。
    */
   private static void outlineFace(Cube source, Polygon polygon, float offset, Identifier texture, Silhouette silhouette, List<Cube> out, boolean recessDepth) {
      Vertex[] vertices = polygon.vertices();
      if (vertices.length < 4) {
         return;
      }

      Vector3f origin = new Vector3f(vertices[0].x(), vertices[0].y(), vertices[0].z());
      Vector3fc normal = polygon.normal();

      Vector3f edgeU = new Vector3f(vertices[1].x() - vertices[0].x(), vertices[1].y() - vertices[0].y(), vertices[1].z() - vertices[0].z());
      Vector3f edgeV = new Vector3f(vertices[3].x() - vertices[0].x(), vertices[3].y() - vertices[0].y(), vertices[3].z() - vertices[0].z());
      float lengthU = edgeU.length();
      float lengthV = edgeV.length();
      if (lengthU < 1.0E-5F || lengthV < 1.0E-5F) {
         return;
      }

      CubeAccessor accessor = (CubeAccessor) source;
      float textureWidth = accessor.enchantment_outline$textureWidth();
      float textureHeight = accessor.enchantment_outline$textureHeight();
      float u0 = vertices[0].u();
      float v0 = vertices[0].v();
      float spanU = vertices[1].u() - u0;
      float spanV = vertices[3].v() - v0;
      int cols = GeometryMath.texelCount(Math.abs(spanU) * textureWidth);
      int rows = GeometryMath.texelCount(Math.abs(spanV) * textureHeight);
      edgeU.div(lengthU);
      edgeV.div(lengthV);

      float cellU = lengthU / (float)cols;
      float cellV = lengthV / (float)rows;
      ArmorTextureAlpha alpha = ArmorTextureAlpha.of(texture);
      OutlineTracer.Occupancy occupancy = (col, row) -> alpha.solidAt(u0 + ((float)col + 0.5F) / (float)cols * spanU,
          v0 + ((float)row + 0.5F) / (float)rows * spanV);
      // 描边剪影二选一（第三人称与第一人称逐件路径同用 FILL，靠随后的本体绘制抠环）：
      // FILL 沿 alpha 剪影填成向外胀 offset 的实体面（整套并成一个外轮廓，靠本体重画在上方挖掉内部）；
      // OUTER 只追最外轮廓（排除贴图里的镂空洞，马铠/马鞍那类带洞的大平面盒用它才不会描出一堆内线、也不会把洞胀成实心 blob）。
      // 立体化：z 方向从“贴面 ±DEPTH_EXTENT 薄片”改为“内缩 DEPTH_EXTENT、外胀 offset”的实体，配合 ALL_SIDES 得到有厚度的框。
      List<OutlineSilhouette.Quad> bars = switch (silhouette) {
         // FILL 与 OUTER 统一取 CORNER_SCALE(=1.0)：转角满外扩、棱角分明，与玩家盔甲边角风格一致。
         case FILL -> OutlineTracer.fill(cols, rows, occupancy, 0.0F, 0.0F, cellU, cellV, offset, -DEPTH_EXTENT, offset, CORNER_SCALE);
         case OUTER -> OutlineTracer.traceOuter(cols, rows, occupancy, 0.0F, 0.0F, cellU, cellV, offset, INSET, -DEPTH_EXTENT, offset, CORNER_SCALE);
      };

      for (OutlineSilhouette.Quad bar : bars) {
         out.add(barCube(accessor, origin, edgeU, edgeV, normal, bar, recessDepth));
      }
   }

   /** 面局部矩形薄条 → 模型坐标下的 <b>实心</b> Cube（保留全部 6 面）：侧壁使它在任意角度都不消失。绑纯白，故 UV 无所谓。 */
   private static Cube barCube(CubeAccessor accessor, Vector3f origin, Vector3f edgeU, Vector3f edgeV, Vector3fc normal, OutlineSilhouette.Quad bar, boolean recessDepth) {
      // 条在面局部坐标里是轴对齐矩形，而 edgeU/edgeV/normal 各自沿一条模型坐标轴，所以每个轴的范围就是三条边在该轴
      // 上投影范围的直接相加。逐个枚举 8 个角点取 min/max 也能算，但要为每个描边盒临时分配三个 float[]——
      // 一个零件动辄上千条，这些垃圾不值得。先把端点排好大小，下面只按“沿该边取低/高端”取分量。
      float u1 = Math.min(bar.x1(), bar.x2());
      float u2 = Math.max(bar.x1(), bar.x2());
      float v1 = Math.min(bar.y1(), bar.y2());
      float v2 = Math.max(bar.y1(), bar.y2());
      // 深度补层专用（recessDepth）：薄条不再沿法线内陷，也不往前挤（原来 bar.z2()=+offset 压在本体之前，会顶掉本体
      // 深度、被 deferred 用“本体颜色+更近深度”算成黑边，也是流光误判回滚的根源）。薄片整体退到本体表面平面
      // <b>之后</b>（z∈[-0.02,-0.01]，即表面后 1/64~1/32 格），而不是贴平 z=0：实测贴平并不可靠——补层盒的顶点是
      // origin+edgeU·u+edgeV·v 重合成的，与原版四顶点存在 1-ulp 舍入差，部分像素被算成比本体更近→写进 depthtex0；
      // 近相机处 photon 复核容差 tol=max(ABS,0.10·front_1mz) 中 front_1mz 本身趋近 0、容差失效，本体流光就被误判
      // 成被遮——表现为“片状丢失集中在近处、远处正常”。退到平面后任何本体像素上补层必输于已有本体深度、被
      // 深度测试剪剔（方向无关），从构造上消灭“补层垫成本体前表面”整类误判；rim 光晕像素（本体足迹外、无本体
      // 深度）照常写入近似平面→天空背景轮廓救回、玩家皮肤半透明层隔挡、链尾重放遮挡全部保留（0.01 格差异
      // 远小于这些语义的尺度）。背面/边角面不再被误推。
      float z1 = recessDepth ? -0.02F : Math.min(bar.z1(), bar.z2());
      float z2 = recessDepth ? -0.01F : Math.max(bar.z1(), bar.z2());

      float minX = origin.x() + low(edgeU.x, u1, u2) + low(edgeV.x, v1, v2) + low(normal.x(), z1, z2);
      float minY = origin.y() + low(edgeU.y, u1, u2) + low(edgeV.y, v1, v2) + low(normal.y(), z1, z2);
      float minZ = origin.z() + low(edgeU.z, u1, u2) + low(edgeV.z, v1, v2) + low(normal.z(), z1, z2);
      float maxX = origin.x() + high(edgeU.x, u1, u2) + high(edgeV.x, v1, v2) + high(normal.x(), z1, z2);
      float maxY = origin.y() + high(edgeU.y, u1, u2) + high(edgeV.y, v1, v2) + high(normal.y(), z1, z2);
      float maxZ = origin.z() + high(edgeU.z, u1, u2) + high(edgeV.z, v1, v2) + high(normal.z(), z1, z2);

      return new Cube(accessor.enchantment_outline$u(), accessor.enchantment_outline$v(),
          minX, minY, minZ,
          maxX - minX, maxY - minY, maxZ - minZ,
          0.0F, 0.0F, 0.0F, false,
          accessor.enchantment_outline$textureWidth(), accessor.enchantment_outline$textureHeight(),
          ALL_SIDES);
   }

   /** 沿这条边走到区间 {@code [from, to]}（已保证 from<=to）低端的那一端分量。 */
   private static float low(float edge, float from, float to) {
      return (edge >= 0.0F ? from : to) * edge;
   }

   /** 沿这条边走到区间 {@code [from, to]} 高端的那一端分量。 */
   private static float high(float edge, float from, float to) {
      return (edge >= 0.0F ? to : from) * edge;
   }

   /** 子零件局部空间→父零件局部空间：用同一个 translateAndRotate 现算，不碰零件状态。 */
   private static Matrix4f partToLocal(ModelPart part) {
      PoseStack scratch = POSE_SCRATCH.get();
      scratch.setIdentity();
      part.translateAndRotate(scratch);
      return new Matrix4f(scratch.last().pose());
   }

   /** 一个“克隆零件 ← 原始零件”的配对：flush 时把原始零件的实时姿态拷进克隆零件。 */
   private record PoseLink(ModelPart target, ModelPart source) {
   }

   /**
    * 克隆出来的根模型。<b>不</b>自己跑动画，而是在 {@code setupAnim} 里把原始盔甲零件的当前姿态拷进对应的克隆零件：
    * 收集器在 flush 时会先按渲染状态摆好原始模型（也就是画在实体身上的那份盔甲），再轮到我们这份描边壳；此时
    * 原始零件的姿态就是本体可见姿态，直接拷贝过来，描边壳就与本体逐零件完全同姿态。这比“采集瞬间烘一次姿态”更
    * 鲁棒：四足实体（马铠）在采集与 flush 之间可能被别的佩戴层重摆，烘死的姿态会追不上、表现为整体偏移。
    */
   private static final class SnapshotModel extends Model<Object> {
      @Nullable
      private final List<PoseLink> poseLinks;

      SnapshotModel(ModelPart root, Function<Identifier, RenderType> renderType, @Nullable List<PoseLink> poseLinks) {
         super(root, renderType);
         this.poseLinks = poseLinks;
      }

      @Override
      public void setupAnim(Object state) {
         if (this.poseLinks != null) {
            for (PoseLink link : this.poseLinks) {
               ModelPart source = link.source();
               link.target().loadPose(new PartPose(
                   source.x, source.y, source.z,
                   source.xRot, source.yRot, source.zRot,
                   source.xScale, source.yScale, source.zScale));
            }
         }
      }
   }
}