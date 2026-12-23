package com.outline.client.geometry.pack3d;

import com.outline.client.geometry.armor.ArmorTextureAlpha;
import com.outline.client.geometry.common.GeometryMath;
import com.outline.client.geometry.common.OutlineHull;
import com.outline.client.geometry.common.OutlineSilhouette;
import com.outline.client.geometry.common.OutlineTracer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * 轮廓几何描绘层 · 材质包 3D 兼容支路：立体模型（含材质包把原本 2D 的 {@code item/generated} 换成 3D 的那一类，
 * 例如 Actually 3D Stuff / 不死图腾）的<b>逐面 alpha 描边</b>。
 *
 * <p>每个带贴图的面用自己的 alpha 栅格沿该面法线 {@link OutlineTracer#traceOuter} 出薄条，生成 6 面实体棱柱——
 * 与盔甲 {@code ArmorModelThickener.outlineFace} 完全同构：有图集精灵按纹素采样，无精灵但有实体贴图按
 * {@link ArmorTextureAlpha} 采归一化 UV。正/背两面各自沿法线外胀，本体重绘抠掉壳内部后只留最外圈 rim，
 * 任何角度都连续可见。
 *
 * <p>路径演进：「全模型外接矩形并集」被粗栅格量化成台阶色块；其后的「纹素掩码并集单环」把 3D 模型压成 2D 剪影、
 * 展示框与手上形状不一致，BUGS.md 已整体否决（原 {@code addAlphaUnionRing} 已删除）。最终定为逐面描边，
 * 与盔甲参考实现参数统一：{@link #CORNER_SCALE}=1.0 角补块、z∈[-{@link #FACE_BACK}, +thickness]、6 面棱柱。
 *
 * <p>退化路径：既无精灵也无实体贴图的面（盾牌 / 三叉戟读不到 alpha）走几何矩形并集（格长 {@link #UNION_CELL}，
 * 见 {@link #addUnionRing}）；单张面 alpha 读不到时退化为整面外缘矩形（{@link #addOuterBorder}）。
 *
 * <p>本层只产线条几何（{@link OutlineHull} 列表），不碰任何 GL 状态；光影/视角分流由渲染层负责。两个前端、
 * 同一条分流：烘焙 quad（{@link #build}）与实体模型抽出的真实立方体面（{@link #buildFromFaces}，盾牌 / 三叉戟
 * 走这里）都进 {@link #compute}；坐标一律是<b>模型像素单位</b>。
 */
public final class FaceHullBuilder {
   private static final Map<CacheKey, List<OutlineHull>> CACHE = new ConcurrentHashMap<>();
   /** 缓存上限：厚度滑杆每改一档就新增一套几何，长会话下需封顶；超限即整表清空（重载成本低，远小于内存泄漏代价）。 */
   private static final int CACHE_MAX = 1024;
   /**
    * 薄条往剪影内侧吃进去的宽度（模型单位）。改成 0.0F 让 traceOuter 薄条完全落在本体 alpha 边界外部，
    * 与 ArmorModelThickener.INSET 保持一致 → 线条紧贴轮廓、无向内缩进产生的视觉缝隙。
    */
   private static final float FACE_INSET = 0.0F;
   /**
    * 薄条往面法线负方向吃进去的深度（模型像素）：与 ArmorModelThickener 对齐，让 rim 略微埋入面后覆盖接缝，
    * 外沿再沿法线外胀到 +thickness。所有描边路径（逐面 / 外缘矩形）统一用这一档，消除 z 挤出不一致。
    */
   private static final float FACE_BACK = 0.0625F;
   /**
    * 转角处描边外延比例：与 {@code ArmorModelThickener.CORNER_SCALE=1.0F} 完全对齐。
    * 满外延让转角那格横向外扩不砍半 → 外轮廓 = 剪影沿四向均匀胀 offset 的并集边界 → 棱角分明的直角、整圈等宽连续。
    * 0.5F 造成"转角缺一块→显圆滑"（重锤3D变角圆润）。
    */
   private static final float CORNER_SCALE = 1.0F;
   /**
    * 并集栅格的格长（模型像素）：原版立方体坐标都是 1/4 像素的整数倍，这一档能让并集边界落在格线上，
    * 不会把环量化成台阶；同时把盾牌 16×16 的面锁在 64×64 格以内。
    */
   private static final float UNION_CELL = 0.125F;

   private FaceHullBuilder() {
   }

   public static void clearCache() {
      CACHE.clear();
   }

   /** 烘焙 quad 前端：顶点单位换算（block → 模型像素）与精灵取出都在 {@link #faces}。 */
   public static List<OutlineHull> build(List<BakedQuad> quads, float thickness) {
      return cached(quads, thickness, () -> {
         List<Face> faces = faces(quads);
         return compute(faces, thickness);
      });
   }

   /**
    * 面列表前端：几何不来自烘焙 quad（盾牌 / 三叉戟那种由实体模型立方体面抽出的 {@link Face}）时从这里进，
    * 与 {@link #build} 共用同一条逐面实现和同一份缓存。
    *
    * <p>缓存键含传入的面列表本身，所以调用方必须复用同一份列表（见 {@code geometry.model.ModelFaces}）：
    * 每帧新建一份等价列表会让缓存永不命中，而逐面 alpha 追踪是本层最贵的一步。
    */
   public static List<OutlineHull> buildFromFaces(List<Face> faces, float thickness) {
      return cached(faces, thickness, () -> compute(faces, thickness));
   }

   private static List<OutlineHull> cached(Object owner, float thickness, Supplier<List<OutlineHull>> geometry) {
      if (CACHE.size() > CACHE_MAX) {
         CACHE.clear();
      }
      CacheKey key = new CacheKey(owner, thickness);
      List<OutlineHull> result = CACHE.get(key);
      if (result != null) {
         return result;
      }
      result = geometry.get();
      CACHE.put(key, result);
      return result;
   }

   private static List<OutlineHull> compute(List<Face> faces, float thickness) {
      List<OutlineHull> hulls = new ArrayList<>(faces.size());
      List<Face> unionFaces = new ArrayList<>();
      List<TexturedPlane> planes = new ArrayList<>();
      int dbgSpriteNull = 0;
      int dbgSpriteOk = 0;
      int dbgOuterBorder = 0;

      for (Face face : faces) {
         // 既无图集精灵也无实体贴图：读不到任何 alpha，只能走几何矩形并集（盾牌/三叉戟的退化面）。
         if (face.sprite() == null && face.texture() == null) {
            unionFaces.add(face);
            dbgSpriteNull++;
            continue;
         }
         dbgSpriteOk++;
         Frame frame = frameOf(face.positions());
         if (frame == null || isSliver(frame.lengthU(), frame.lengthV())) {
            continue;
         }
         // 统一走逐面 alpha 描边：有精灵按图集结纹素采样，无精灵但有实体贴图按 ArmorTextureAlpha 采归一化 UV
         // （与 ArmorModelThickener.outlineFace 同构）。alpha 读不到（null）才退化为整面外缘矩形。
         Alpha alpha = sampleAlpha(face, frame);
         if (alpha != null && alpha.allTransparent()) {
            continue;
         }
         if (alpha == null) {
            dbgOuterBorder++;
            addOuterBorder(hulls, frame, thickness, true);
            continue;
         }
         planes.add(new TexturedPlane(face, frame, alpha));
      }

      // 所有带贴图的面统一走逐面纹素精度描边（与 ArmorModelThickener.outlineFace 同构）。
      // 不再按全不透明/有alpha分流——全不透明面分流到全局投影并集会把模型压成 2D 方形大轮廓，
      // 完全偏离立体描边（BUGS.md N 段已否决该路径）。
      addPerFaceOutline(hulls, planes, thickness);
      if (!unionFaces.isEmpty()) {
         addUnionRing(hulls, unionFaces, thickness);
      }

      System.out.println("[OutlineDebug] FaceHullBuilder.compute: totalFaces=" + faces.size()
          + " spriteNull=" + dbgSpriteNull + " spriteOk=" + dbgSpriteOk
          + " planes=" + planes.size()
          + " unionFaces=" + unionFaces.size()
          + " outerBorder=" + dbgOuterBorder
          + " hulls=" + hulls.size() + " thickness=" + thickness);

      return hulls;
   }

   /**
    * 逐面 alpha 描边（与 {@code ArmorModelThickener.outlineFace} 同构）：每个带贴图的面用自己的 alpha 栅格
    * {@link OutlineTracer#traceOuter} 出薄条，沿该面法线从内缩 -0.0625 外胀到 +thickness，生成 6 面实体棱柱。
    * 正/背两面各自沿法线外胀，本体重绘抠掉壳内部后只留最外圈 rim——任何角度都连续可见。
    */
   private static void addPerFaceOutline(List<OutlineHull> hulls, List<TexturedPlane> planes, float thickness) {
      int dbgSkipped = 0;
      int dbgDedup = 0;
      int dbgAllOpaque = 0;
      int dbgRealMask = 0;
      // 每个面的模型空间 AABB：[minX,maxX,minY,maxY,minZ,maxZ]。
      // 外框过滤（almostContains 只用 [0..3] 即 XY）与重合去重（nearlySameAABB 用全 6 分量）共用。
      float[][] aabbs = new float[planes.size()][];
      for (int i = 0; i < planes.size(); i++) {
         float[] pos = planes.get(i).face().positions();
         float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
         float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
         float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
         for (int v = 0; v < 4; v++) {
            minX = Math.min(minX, pos[v * 3]);     maxX = Math.max(maxX, pos[v * 3]);
            minY = Math.min(minY, pos[v * 3 + 1]); maxY = Math.max(maxY, pos[v * 3 + 1]);
            minZ = Math.min(minZ, pos[v * 3 + 2]); maxZ = Math.max(maxZ, pos[v * 3 + 2]);
         }
         aabbs[i] = new float[]{minX, maxX, minY, maxY, minZ, maxZ};
      }
      // 已保留面索引：几何位置几乎相同的面（材质包动画帧多份重合几何）只描一次，避免叠加把线条描粗。
      List<Integer> kept = new ArrayList<>();

      for (int i = 0; i < planes.size(); i++) {
         TexturedPlane plane = planes.get(i);
         float[] aabi = aabbs[i];

         // 1) 外框过滤：每边比另一个面大 0.05~0.6 的 cube_outline 外框面，跳过（不参与光栅化描边）。
         boolean isOutlineShell = false;
         for (int j = 0; j < planes.size(); j++) {
            if (i == j) continue;
            if (almostContains(aabi, aabbs[j])) {
               isOutlineShell = true;
               break;
            }
         }
         if (isOutlineShell) {
            dbgSkipped++;
            continue;
         }

         // 2) 重合去重：AABB 六分量都在容差内（0.05）视为同一几何，只描第一份。
         //    Actually 3D Stuff 把同一立方体复制 14 份做动画帧，几何完全重合，不去重则线条叠加 14 层变粗。
         boolean duplicate = false;
         for (int k : kept) {
            if (nearlySameAABB(aabi, aabbs[k], 0.05F)) {
               duplicate = true;
               break;
            }
         }
         if (duplicate) {
            dbgDedup++;
            continue;
         }
         kept.add(i);

         Frame frame = plane.frame();
         Alpha alpha = plane.alpha();
         int cols = alpha.cols();
         int rows = alpha.rows();
         if (cols < 1 || rows < 1) continue;
         if (alpha.allOpaque()) {
            dbgAllOpaque++;
         } else {
            dbgRealMask++;
         }
         float cellU = frame.lengthU() / (float)cols;
         float cellV = frame.lengthV() / (float)rows;
         int finalCols = cols;
         int finalRows = rows;
         OutlineTracer.Occupancy occupancy = (col, row) -> alpha.solid(col, row);
         // 与 ArmorModelThickener（三叉戟/盾牌/盔甲）逐位对齐：CORNER_SCALE=1.0 角补块、角补块前端
         // cornerZ2=thickness 与边条齐平外凸。三叉戟走完全相同的几何参数却无凸角突出，证明角补块外凸本身
         // 不是元凶——贴面（cornerZ2=0）反而让角补块与外凸边条在角点处形成 z 向台阶，斜视角看成棱角。
         // 凸角多面叠加的内部一律交由随后的本体重绘抠环（与盔甲同机制），故几何侧只做对齐、不另搞钳平。
         float cornerScale = CORNER_SCALE;
         List<OutlineSilhouette.Quad> bars = OutlineTracer.traceOuter(
             finalCols, finalRows, occupancy, 0.0F, 0.0F, cellU, cellV, thickness, FACE_INSET,
             -FACE_BACK, thickness, thickness, cornerScale);
         // cullable=true：带面法线，渲染层 OutlineGeometry.box 画完整 6 面真实 3D 深度（不钳 maxZ、不做朝向剔除），
         // 可见性由深度缓冲（本体/世界深度在场）自然决定，与 ArmorModelThickener.barCube 同语义 → 斜视角轮廓连续等宽。
         addBars(hulls, frame, bars, true);
      }
      System.out.println("[OutlineDebug] addPerFaceOutline: planes=" + planes.size()
          + " skippedOutline=" + dbgSkipped + " dedup=" + dbgDedup
          + " allOpaque=" + dbgAllOpaque + " realMask=" + dbgRealMask + " hulls=" + hulls.size());
   }

   /**
    * 两个面的模型空间 AABB 六分量差值都小于 {@code tol} 时视为几何重合（用于动画帧多份重合几何去重）。
    * tol=0.05 既能吸收浮点误差，又小于 cube_outline 外框每边多出的 0.2，不会把外框误判成本体。
    */
   private static boolean nearlySameAABB(float[] a, float[] b, float tol) {
      for (int c = 0; c < 6; c++) {
         if (Math.abs(a[c] - b[c]) >= tol) {
            return false;
         }
      }
      return true;
   }

   private static boolean almostContains(float[] outer, float[] inner) {
      float tol = 0.15F;
      float maxGap = 0.6F;
      float gapP0 = outer[0] - inner[0];
      float gapP1 = inner[1] - outer[1];
      float gapQ0 = outer[2] - inner[2];
      float gapQ1 = inner[3] - outer[3];
      if (gapP0 > tol || gapP1 > tol || gapQ0 > tol || gapQ1 > tol) {
         return false;
      }
      float marginP = (inner[0] - outer[0]) + (outer[1] - inner[1]);
      float marginQ = (inner[2] - outer[2]) + (outer[3] - inner[3]);
      return marginP > 0.05F && marginP <= maxGap && marginQ > 0.05F && marginQ <= maxGap;
   }

   /**
    * 无图集精灵的实体模型面（盾牌 / 三叉戟）：与剑同一条天条——只描<b>朝向视线的那一面</b>。
    *
    * <p>剑的环来自物品<b>正面</b>贴图（z=8 平面）的 alpha 剪影，背面/侧面从不参与。这里同构：只取法线
    * {@code n.z > 0} 的正面投到 XY 求并集（前后两面本就重合，剔背面不改变剪影），对并集最外边界
    * {@link OutlineTracer#traceOuter} 出<b>一圈</b>细条——不是逐面各描（那会把每个小部件描成一坨碎框），
    * 而是部件共边合并后的单一外轮廓，齿缝这类真正空腔仍会描到（它们与外部连通）。
    *
    * <p>环所在平面取<b>面积最大的那个正面</b>的深度：三叉戟各齿/杆正面同在 z=+0.5（即本体前表面，与剑环
    * 钳在物品前平面上同构）；盾牌主正面是盾板前面 z=-1（与参考版 {@code z∈[-2-t, -1+t]} 落在同一块板上），
    * 不会被小凸饰（z=+5 的沿/饰）把平面拽离本体。条带从最靠前表面 {@code maxZ} 向 {@code +thickness} 外胀，
    * 外沿始终贴在前表面上（与剑环贴物品前平面同构）。
    */
   private static void addUnionRing(List<OutlineHull> hulls, List<Face> faces, float thickness) {
      List<float[]> quads = new ArrayList<>();
      float minZ = Float.MAX_VALUE;
      float maxZ = -Float.MAX_VALUE;

      for (Face face : faces) {
         Frame frame = frameOf(face.positions());
         if (frame == null) {
            continue;
         }

         Vector3f n = frame.n();
         if (n.z <= 0.0F) {
            continue;
         }

         float[] pos = face.positions();
         float[] quad = new float[8];
         for (int v = 0; v < 4; ++v) {
            float p = pos[v * 3];
            float q = pos[v * 3 + 1];
            float z = pos[v * 3 + 2];
            quad[v * 2] = p;
            quad[v * 2 + 1] = q;
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
         }
         orderQuad(quad);
         quads.add(quad);
      }

      if (quads.isEmpty()) {
         System.out.println("[OutlineDebug] addUnionRing: no n.z>0 faces, fallback to outerBorder for " + faces.size() + " faces");
         for (Face face : faces) {
            Frame frame = frameOf(face.positions());
            if (frame != null && !isSliver(frame.lengthU(), frame.lengthV())) {
               addOuterBorder(hulls, frame, thickness, false);
            }
         }
         return;
      }

      float minP = Float.MAX_VALUE;
      float maxP = -Float.MAX_VALUE;
      float minQ = Float.MAX_VALUE;
      float maxQ = -Float.MAX_VALUE;
      for (float[] quad : quads) {
         for (int v = 0; v < 4; ++v) {
            minP = Math.min(minP, quad[v * 2]);
            maxP = Math.max(maxP, quad[v * 2]);
            minQ = Math.min(minQ, quad[v * 2 + 1]);
            maxQ = Math.max(maxQ, quad[v * 2 + 1]);
         }
      }
      System.out.println("[OutlineDebug] addUnionRing: quads=" + quads.size()
          + " P=[" + minP + "," + maxP + "] Q=[" + minQ + "," + maxQ + "] Z=[" + minZ + "," + maxZ + "]");

      int cols = GeometryMath.texelCount((maxP - minP) / UNION_CELL);
      int rows = GeometryMath.texelCount((maxQ - minQ) / UNION_CELL);
      float cellP = (maxP - minP) / (float)cols;
      float cellQ = (maxQ - minQ) / (float)rows;
      if (!(cellP > 0.0F) || !(cellQ > 0.0F)) {
         return;
      }

      boolean[] solid = rasterize(quads, minP, minQ, cellP, cellQ, cols, rows);
      Frame plane = new Frame(new Vector3f(minP, minQ, 0.0F), new Vector3f(1.0F, 0.0F, 0.0F),
          new Vector3f(0.0F, 1.0F, 0.0F), new Vector3f(0.0F, 0.0F, 1.0F), maxP - minP, maxQ - minQ);

      float barZ1 = maxZ;
      float barZ2 = maxZ + thickness;

      List<OutlineSilhouette.Quad> bars = OutlineTracer.traceOuter(cols, rows, (col, row) -> solid[row * cols + col],
          0.0F, 0.0F, cellP, cellQ, thickness, FACE_INSET, barZ1, barZ2, CORNER_SCALE);
      addBars(hulls, plane, bars, false);
   }

   /** 把矩形并集栅格化：逐格取中心点，落在<b>任意一个</b>投影四边形内即实心（真实多边形，不再用外接矩形，斜放面不会框成台阶）。 */
   private static boolean[] rasterize(List<float[]> quads, float minP, float minQ, float cellP, float cellQ, int cols, int rows) {
      boolean[] solid = new boolean[cols * rows];

      for (int row = 0; row < rows; ++row) {
         float py = minQ + ((float) row + 0.5F) * cellQ;
         for (int col = 0; col < cols; ++col) {
            float px = minP + ((float) col + 0.5F) * cellP;
            for (float[] quad : quads) {
               if (insideQuad(px, py, quad)) {
                  solid[row * cols + col] = true;
                  break;
               }
            }
         }
      }

      return solid;
   }

   /** 投影四边形的面积（鞋带公式，取绝对值）：用于按面大小加权深度重心。 */
   private static float quadArea(float[] quad) {
      float sum = 0.0F;
      for (int i = 0; i < 4; ++i) {
         int j = (i + 1) & 3;
         sum += quad[i * 2] * quad[j * 2 + 1] - quad[j * 2] * quad[i * 2 + 1];
      }
      return Math.abs(sum) * 0.5F;
   }

   /** 点是否落在投影四边形内：立方体面正交投影保凸，逐边叉积同号即在内部。 */
   private static boolean insideQuad(float px, float py, float[] quad) {
      int sign = 0;
      for (int i = 0; i < 4; ++i) {
         int j = (i + 1) & 3;
         float dx = quad[j * 2] - quad[i * 2];
         float dy = quad[j * 2 + 1] - quad[i * 2 + 1];
         float cross = dx * (py - quad[i * 2 + 1]) - dy * (px - quad[i * 2]);
         int s = cross > 1.0E-6F ? 1 : (cross < -1.0E-6F ? -1 : 0);
         if (s != 0) {
            if (sign == 0) {
               sign = s;
            } else if (sign != s) {
               return false;
            }
         }
      }
      return true;
   }

   /**
    * 把投影四边形的 4 点按绕质心的极角重排，保证是简单凸环：{@link #insideQuad} 依赖首尾相接的凸序，
    * 而 {@code polygon.vertices()} 的原始顺序经带旋转/镜像的姿态矩阵投影到 XY 后可能出现对角交错（蝴蝶结），
    * 会让一半区域被误判为外部——表现为只有半件物品描到边。
    */
   private static void orderQuad(float[] quad) {
      float cx = (quad[0] + quad[2] + quad[4] + quad[6]) / 4.0F;
      float cy = (quad[1] + quad[3] + quad[5] + quad[7]) / 4.0F;
      float[] ang = new float[4];
      for (int v = 0; v < 4; ++v) {
         ang[v] = (float) Math.atan2(quad[v * 2 + 1] - cy, quad[v * 2] - cx);
      }
      // 4 元素插入排序（按极角升序）。
      for (int i = 1; i < 4; ++i) {
         float px = quad[i * 2], py = quad[i * 2 + 1], pa = ang[i];
         int jx = i - 1;
         while (jx >= 0 && ang[jx] > pa) {
            quad[(jx + 1) * 2] = quad[jx * 2];
            quad[(jx + 1) * 2 + 1] = quad[jx * 2 + 1];
            ang[jx + 1] = ang[jx];
            --jx;
         }
         quad[(jx + 1) * 2] = px;
         quad[(jx + 1) * 2 + 1] = py;
         ang[jx + 1] = pa;
      }
   }

   /**
    * 整面外缘：把整个面当成一块 1×1 的全实心栅格交给 {@link OutlineTracer#traceOuter}，
    * 于是只在面的四条外边各出一条带（外加四个角块），内部一根都不画。
    */
   private static void addOuterBorder(List<OutlineHull> hulls, Frame frame, float thickness, boolean cullable) {
      // 与 addPerFaceOutline / ArmorModelThickener 逐位对齐：角补块 cornerZ2=thickness 与边条齐平外凸。
      addBars(hulls, frame, OutlineTracer.traceOuter(1, 1, (col, row) -> true, 0.0F, 0.0F,
          frame.lengthU(), frame.lengthV(), thickness, FACE_INSET, -FACE_BACK, thickness, thickness, CORNER_SCALE), cullable);
   }

   private static void addBars(List<OutlineHull> hulls, Frame frame, List<OutlineSilhouette.Quad> bars, boolean cullable) {
      // cullable 为真时把本面外向法线打在每条带上，渲染层据此只画朝向当前视线那一面；为假时法线零（与视角无关）。
      float nx = cullable ? frame.n().x : 0.0F;
      float ny = cullable ? frame.n().y : 0.0F;
      float nz = cullable ? frame.n().z : 0.0F;
      for (OutlineSilhouette.Quad bar : bars) {
         hulls.add(new OutlineHull(prismCorners(frame, bar), nx, ny, nz));
      }
   }

   private static float[] prismCorners(Frame frame, OutlineSilhouette.Quad bar) {
      float[] xs = new float[]{bar.x1(), bar.x2(), bar.x2(), bar.x1()};
      float[] ys = new float[]{bar.y1(), bar.y1(), bar.y2(), bar.y2()};
      float[] corners = new float[24];

      for(int i = 0; i < 4; ++i) {
         float onPlaneX = frame.origin().x + frame.u().x * xs[i] + frame.v().x * ys[i];
         float onPlaneY = frame.origin().y + frame.u().y * xs[i] + frame.v().y * ys[i];
         float onPlaneZ = frame.origin().z + frame.u().z * xs[i] + frame.v().z * ys[i];
         corners[i * 3] = onPlaneX + frame.n().x * bar.z1();
         corners[i * 3 + 1] = onPlaneY + frame.n().y * bar.z1();
         corners[i * 3 + 2] = onPlaneZ + frame.n().z * bar.z1();
         corners[(i + 4) * 3] = onPlaneX + frame.n().x * bar.z2();
         corners[(i + 4) * 3 + 1] = onPlaneY + frame.n().y * bar.z2();
         corners[(i + 4) * 3 + 2] = onPlaneZ + frame.n().z * bar.z2();
      }

      return corners;
   }

   private static List<Face> faces(List<BakedQuad> quads) {
      List<Face> out = new ArrayList<>(quads.size());

      for(BakedQuad quad : quads) {
         float[] positions = new float[12];
         float[] uvs = new float[8];

         for(int v = 0; v < 4; ++v) {
            Vector3fc position = quad.position(v);
            positions[v * 3] = position.x() * 16.0F;
            positions[v * 3 + 1] = position.y() * 16.0F;
            positions[v * 3 + 2] = position.z() * 16.0F;
            long packed = quad.packedUV(v);
            uvs[v * 2] = UVPair.unpackU(packed);
            uvs[v * 2 + 1] = UVPair.unpackV(packed);
         }

         out.add(new Face(positions, uvs, quad.materialInfo().sprite(), null));
      }

      return out;
   }

   /** 面顶点按三元组存放，取第 {@code index} 个角点为向量。 */
   private static Vector3f vertex(float[] face, int index) {
      return new Vector3f(face[index * 3], face[index * 3 + 1], face[index * 3 + 2]);
   }

   private static Frame frameOf(float[] face) {
      Vector3f origin = vertex(face, 0);
      Vector3f u = vertex(face, 1).sub(origin);
      Vector3f v = vertex(face, 3).sub(origin);
      Vector3f n = new Vector3f(u).cross(v);
      float lengthU = u.length();
      if (lengthU < 1.0E-5F || v.length() < 1.0E-5F || n.length() < 1.0E-5F) {
         return null;
      }

      u.normalize();
      n.normalize();
      v.fma(-u.dot(v), u);
      float lengthV = v.length();
      if (lengthV < 1.0E-5F) {
         return null;
      }

      v.normalize();
      return new Frame(origin, u, v, n, lengthU, lengthV);
   }

   private static Alpha sampleAlpha(Face face, Frame frame) {
      TextureAtlasSprite sprite = face.sprite();
      if (sprite == null) {
         return sampleEntityAlpha(face);
      } else {
         SpriteContents contents = sprite.contents();
         float spanU = sprite.getU1() - sprite.getU0();
         float spanV = sprite.getV1() - sprite.getV0();
         if (contents != null && !(Math.abs(spanU) < 1.0E-9F) && !(Math.abs(spanV) < 1.0E-9F)) {
            int width = contents.width();
            int fullHeight = contents.height();
            int frameCount = Math.max(1, contents.getUniqueFrames().size());
            int frameHeight = fullHeight / frameCount;
            int cols = texelsBetween(face.uvs(), 0, 1, spanU, spanV, width, frameHeight);
            int rows = texelsBetween(face.uvs(), 0, 3, spanU, spanV, width, frameHeight);
            int frameIndex = contents.getUniqueFrames().isEmpty() ? 0 : contents.getUniqueFrames().getInt(0);
            boolean[] mask = new boolean[cols * rows];
            int opaque = 0;

            for(int row = 0; row < rows; ++row) {
               float t = ((float)row + 0.5F) / (float)rows;

               for(int col = 0; col < cols; ++col) {
                  float s = ((float)col + 0.5F) / (float)cols;
                  float u = bilerp(face.uvs()[0], face.uvs()[2], face.uvs()[4], face.uvs()[6], s, t);
                  float v = bilerp(face.uvs()[1], face.uvs()[3], face.uvs()[5], face.uvs()[7], s, t);
                  int x = Mth.clamp((int)((u - sprite.getU0()) / spanU * (float)width), 0, width - 1);
                  int y = Mth.clamp((int)((v - sprite.getV0()) / spanV * (float)frameHeight), 0, frameHeight - 1);
                  if (!contents.isTransparent(frameIndex, x, y)) {
                     mask[row * cols + col] = true;
                     ++opaque;
                  }
               }
            }

            return new Alpha(cols, rows, mask, opaque);
         } else {
            return null;
         }
      }
   }

   /**
    * 实体模型面（盾牌 / 三叉戟）的 alpha 栅格：按 {@link ArmorTextureAlpha} 读实体贴图，沿本面四角的归一化 UV
    * 双线性采样出 {@code cols×rows} 的实心掩码，与盔甲 {@code ArmorModelThickener.outlineFace} 同一机制。
    * 于是每个面沿自己的法线追真实贴图剪影、随视角转动立体保形，不再被压成单平面并集。
    */
   private static Alpha sampleEntityAlpha(Face face) {
      Identifier texture = face.texture();
      if (texture == null) {
         return null;
      }

      ArmorTextureAlpha tex = ArmorTextureAlpha.of(texture);
      float[] uvs = face.uvs();
      float spanU = uvs[2] - uvs[0];
      float spanV = uvs[7] - uvs[1];
      if (Math.abs(spanU) < 1.0E-9F || Math.abs(spanV) < 1.0E-9F) {
         return null;
      }

      int cols = GeometryMath.texelCount(Math.abs(spanU) * (float)tex.width());
      int rows = GeometryMath.texelCount(Math.abs(spanV) * (float)tex.height());
      boolean[] mask = new boolean[cols * rows];
      int opaque = 0;
      for (int row = 0; row < rows; ++row) {
         float t = ((float)row + 0.5F) / (float)rows;
         for (int col = 0; col < cols; ++col) {
            float s = ((float)col + 0.5F) / (float)cols;
            float u = bilerp(uvs[0], uvs[2], uvs[4], uvs[6], s, t);
            float v = bilerp(uvs[1], uvs[3], uvs[5], uvs[7], s, t);
            if (tex.solidAt(u, v)) {
               mask[row * cols + col] = true;
               ++opaque;
            }
         }
      }

      return new Alpha(cols, rows, mask, opaque);
   }

   private static boolean isSliver(float lengthU, float lengthV) {
      return Math.min(lengthU, lengthV) < 0.1F;
   }

   private static int texelsBetween(float[] uvs, int from, int to, float spanU, float spanV, int width, int height) {
      float du = (uvs[to * 2] - uvs[from * 2]) / spanU * (float)width;
      float dv = (uvs[to * 2 + 1] - uvs[from * 2 + 1]) / spanV * (float)height;
      return GeometryMath.texelCount((float)Math.sqrt((double)(du * du + dv * dv)));
   }

   private static float bilerp(float c0, float c1, float c2, float c3, float s, float t) {
      return (1.0F - s) * (1.0F - t) * c0 + s * (1.0F - t) * c1 + s * t * c2 + (1.0F - s) * t * c3;
   }

   private static record CacheKey(Object owner, float thickness) {
   }

   /**
    * 描边的一个面：{@code positions} 是 4 个角点的 {@code x,y,z}（<b>模型像素单位</b>，与厚度同单位），
    * {@code uvs} 是同号排列的 4 组 {@code u,v}。
    *
    * <p>alpha 来源二选一：{@code sprite} 非空（烘焙 quad / 材质包 3D 件，在物品图集里）按精灵采样；
    * {@code sprite} 为空但 {@code texture} 非空（盾牌 / 三叉戟那种实体模型立方体面，贴图不在图集）按
    * {@link ArmorTextureAlpha} 采实体贴图归一化 UV；两者都空才退回几何并集外轮廓。
    */
   public static record Face(float[] positions, float[] uvs, @Nullable TextureAtlasSprite sprite, @Nullable Identifier texture) {
   }

   private static record Frame(Vector3f origin, Vector3f u, Vector3f v, Vector3f n, float lengthU, float lengthV) {
   }

   /** 参与并集单环的正/背大面：几何框 + 纹素 alpha 掩码（全不透明或读不到时为 null/全满，按矩形投影）。 */
   private record TexturedPlane(Face face, Frame frame, @Nullable Alpha alpha) {
   }

   private static record Alpha(int cols, int rows, boolean[] mask, int opaqueCount) {
      boolean solid(int col, int row) {
         return this.mask[row * this.cols + col];
      }

      boolean allOpaque() {
         return this.opaqueCount == this.mask.length;
      }

      boolean allTransparent() {
         return this.opaqueCount == 0;
      }
   }
}