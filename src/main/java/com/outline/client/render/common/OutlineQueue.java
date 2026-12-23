package com.outline.client.render.common;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.outline.client.geometry.common.OutlineGeometry;
import com.outline.client.geometry.common.OutlineHull;
import com.outline.client.render.common.color.OutlineColor;
import com.outline.client.render.common.color.OutlineColor.Feature;
import com.outline.client.render.common.gl.ImmediateGeometry;
import com.outline.client.render.common.pipeline.BodyScreenCopyRenderTypes;
import com.outline.client.render.common.pipeline.OutlineGlintRenderTypes;
import com.outline.client.render.common.pipeline.OutlineHullRenderTypes;
import com.outline.client.render.common.rule.OutlineStyle;
import com.outline.client.render.common.stage.HandDepthMark;
import com.outline.client.render.common.stage.IrisCompat;
import com.outline.client.render.common.stage.OutlineChainTail;
import com.outline.client.render.common.stage.ScreenCopyStage;
import com.outline.client.render.common.state.CurrentItemContext;
import com.outline.client.render.common.state.HeldEntityContext;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.item.ItemStackRenderState.FoilType;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * 渲染轮廓层的<b>光影无关</b>底座：一帧内的描边待重放表，以及「一条记录怎么变成像素」的重放原子。
 *
 * <p>这里没有任何光影分支。分支在 {@link com.outline.client.render.no_shader.NoShaderPass}（关光影）与
 * {@link com.outline.client.render.with_shader.WithShaderPass}（开光影）两个通道里，
 * 它们各自决定「什么时机落像素」。这样分层的好处是：矩阵语义、深度语义、本体重绘时序
 * 这些最容易出 bug 的差异被关在两个通道类里，不会再渗透进公共绘制逻辑。
 *
 * <p>关键：描边环绝不在 {@code submitItem} 里内联画——那样会被本帧后续深色背板/本体盖住。采集阶段只把环几何
 * + 本体 quad 连同姿态缓存进待重放表，随后由通道在固定的时机重放。开光影有三份表、两个时机（细节见
 * {@link com.outline.client.render.with_shader.WithShaderPass}，哪条记录走链前由
 * {@link #HELD_IN_CHAIN_ENABLED} 决定）：链前的两张（第一人称手表
 * {@link #HAND_PENDING}、自己第三人称手持 {@link #HELD_PENDING}）都在本体刚画完的那段当场落进 G-buffer，
 * 链尾的 {@link #PENDING}（展示框 / 掉落 / 别人手持）在整条后链之后落原始色。关光影无链前 / 链尾之分，
 * {@link #HELD_PENDING} 与 {@link #PENDING} 在同一时机并成一份画家顺序重放（{@link #drawWorld}）。
 */
public final class OutlineQueue {
   static final List<Entry> PENDING = new ArrayList<>();
   static final List<Entry> HAND_PENDING = new ArrayList<>();
   /** 本地玩家自己第三人称手持：开光影时走链前，与 {@link #PENDING}（链尾）分开存。 */
   static final List<Entry> HELD_PENDING = new ArrayList<>();

   /** 链尾重放的画家排序表与比较器（近的重放必须晚于远的，不能每帧新建）。 */
   private static final List<Entry> SORTED = new ArrayList<>();
   /** 关光影把两张表合并成一份画家顺序时用的草稿表（关光影无链前 / 链尾之分，见 {@link #drawWorld}）。 */
   private static final List<Entry> MERGED = new ArrayList<>();
   private static final Comparator<Entry> FAR_TO_NEAR = (a, b) -> Double.compare(b.viewDepth(), a.viewDepth());

   /** 诊断：每种物品+本体重绘 renderType 组合只打印一次，避免刷屏。定位"边角突出"是否源于本体重绘深度语义。 */
   private static final Set<String> DIAG_BODY_TYPES = new HashSet<>();

   private OutlineQueue() {
   }

   /** 世界物品（展示框/掉落/第三人称手持）：缓存进待重放表，由链尾或链前统一重放。 */
   public static void captureWorld(
      PoseStack poseStack, ItemStack stack, List<OutlineHull> outlineQuads, List<BakedQuad> itemQuads,
      int[] tintLayers, int light, int overlay, FoilType foilType
   ) {
      boolean held = heldInWorld();
      Entry entry = paperDoll(poseStack, stack, outlineQuads, itemQuads, tintLayers, light, overlay, foilType);
      if (held) {
         keepLatest(HELD_PENDING, entry, false);
      } else {
         keepLatest(PENDING, entry, true);
      }
   }

   /**
    * 世界表 · 把<b>画家排序原点当场交给重放</b>的一条 capture。投掷出的三叉戟由实体渲染通道提交，那份提交期状态
    * （{@link HeldEntityContext} 的持有者与其世界坐标、{@link CurrentItemContext} 的展示上下文）都是上一次物品提交
    * 留下的残值，照读会把排序键算错 → 与展示框重叠时近者的环被远者的本体重绘啃掉。故只信调用方传来的世界坐标。
    *
    * <p>去重键固定 {@code -1}：按世界物品那条规则逐条追加（一个实体一条记录，与展示框 / 掉落同一待遇）。
    * 本体交空表：特殊模型没有可重绘的烘焙 quad，{@code light}/{@code overlay} 只是随条目存下来、不参与落像素。
    */
   public static void captureWorldAt(
      PoseStack poseStack, ItemStack stack, List<OutlineHull> outlineQuads, @Nullable Vec3 origin, int light, int overlay
   ) {
      Entry entry = paperDoll(poseStack, stack, outlineQuads, List.of(), null, light, overlay, null, -1, ItemDisplayContext.NONE, viewDepth(origin));
      keepLatest(PENDING, entry, true);
   }

   /**
    * 闸：自己第三人称手持的描边是否搬到链前写 G-buffer（当前：关 —— 2026-11-06 实测：开闸后颜色虽与
    * 第一人称统一了，但环进世界 G-buffer 会被 bloom 晕出一层“最里层深色贴图”（B10），观感退化，回退）。
    *
    * <p>关 = 链尾基线：条目进世界表 {@link #PENDING}，由链尾的 {@code third_person} 三格重放（环 →
    * 本体盖回；开光影下盖回那一笔是屏幕拷贝取回光影合成的本体像素，见 {@link #drawBodyFromScreen}）。
    * 环颜色统一改走链尾等效 tonemap 近似（{@code OutlineHullRenderTypes#hullToned()}），不再依赖本闸。
    *
    * <p>开 = 与第一人称同一时机、同一管线（环进链前 G-buffer、本体链前真实光照重绘）：颜色统一但
    * 环会吃世界 bloom → 本体边缘内侧那圈淡色晕（实测不可接受）。基础设施全套保留，仅本闸为关。
    * 逐条排查见 {@code OutlineHullRenderTypes#shaderHand()} 与 {@code BUGS.md} B10。
    */
   private static final boolean HELD_IN_CHAIN_ENABLED = false;

   /**
    * 这条记录是不是「本地玩家在第二 / 三人称里拿在手上的物品」。
    *
    * <p>字节码实锤 {@code GameRenderer.renderItemInHand} 在非第一人称直接 return —— 第三人称看到的持有物品
    * 是<b>实体通道</b>画的（{@code AvatarRenderer.renderRightHand} 那一路），提交时 {@code handPhase} 为假、
    * display 是 {@code THIRD_PERSON_*_HAND}，所以它进的是世界表而不是手部表。判据再钉住「持有者就是本地
    * 玩家」：别人手上的同一件物品也是 {@code THIRD_PERSON_*}，但它不走这条链前路径（只要求自己的第三人称
    * 与第一人称一致）。
    */
   private static boolean heldInWorld() {
      if (!HELD_IN_CHAIN_ENABLED) {
         return false;
      }
      ItemDisplayContext context = CurrentItemContext.context();
      boolean heldBothHands = context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND || context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
      return heldBothHands && HeldEntityContext.isStrictlyLocalPlayer();
   }

   /**
    * 第一人称手持：条目只存<b>姿态</b>，不存相机。
    *
    * <p>两条通道都在<b>采集它的那次手部绘制自身结束之后、同一通道内</b>落像素（关光影：原版手部；开光影：
    * Iris 手部通道），于是 live 投影 / model-view 就是本体刚用过的那一套，环与本体天然同帧同矩阵。
    * 旧实现靠 {@code CameraSnapshot} 把矩阵搬去链尾，隔着一次时机与一套后处理，本体深度又不在链尾的
    * 深度缓冲里，只能把环的可见性改成恒通过 → 逐面环的背面条带全部落屏 → 线条比关光影粗一倍。
    */
   public static void captureHand(
      PoseStack poseStack, ItemStack stack, List<OutlineHull> outlineQuads, List<BakedQuad> itemQuads,
      int[] tintLayers, int light, int overlay, FoilType foilType
   ) {
      // 第一人称副手（FIRST_PERSON_LEFT_HAND）整条丢弃：原版第一人称根本不把副手提交到屏幕，而重放
      // 只有主手一组矩阵，副手条目被它一并重放 → 屏幕左侧凭空多出一件「只有环、没有本体」的幽灵物品
      // （左手持镐、右手持三叉戟时左侧凭空多出三叉戟大环的根因）。第三人称副手不经过这里（handPhase 下 display 为
      // THIRD_PERSON_*，走世界表），不受影响。
      if (CurrentItemContext.context() == ItemDisplayContext.FIRST_PERSON_LEFT_HAND) {
         return;
      }
      keepLatest(HAND_PENDING, paperDoll(poseStack, stack, outlineQuads, itemQuads, tintLayers, light, overlay, foilType), false);
   }

   private static Entry paperDoll(
      PoseStack poseStack, ItemStack stack, List<OutlineHull> outlineQuads, List<BakedQuad> itemQuads,
      int[] tintLayers, int light, int overlay, FoilType foilType
   ) {
      return paperDoll(poseStack, stack, outlineQuads, itemQuads, tintLayers, light, overlay, foilType,
          holderKey(), CurrentItemContext.context(), viewDepth());
   }

   /**
    * 条目自成一次提交：把提交瞬间的<b>两份</b>姿态各存一份（本体用 {@code itemPose}，环在它基础上再乘 1/16），
    * 其余字段都是当场读不到的上下文，只能由调用方给（见 {@link #captureWorldAt}）。
    */
   private static Entry paperDoll(
      PoseStack poseStack, ItemStack stack, List<OutlineHull> outlineQuads, List<BakedQuad> itemQuads,
      int[] tintLayers, int light, int overlay, FoilType foilType, int holder, ItemDisplayContext context, double viewDepth
   ) {
      PoseStack.Pose itemPose = poseStack.last().copy();
      poseStack.pushPose();
      poseStack.scale(0.0625F, 0.0625F, 0.0625F);
      PoseStack.Pose outlinePose = poseStack.last().copy();
      poseStack.popPose();
      return new Entry(outlinePose, outlineQuads, stack, itemPose, itemQuads, tintLayers == null ? null : tintLayers.clone(), light, overlay, foilType, holder, viewDepth, context, CellMatrix.categoryOf(stack));
   }

   private static int holderKey() {
      ItemDisplayContext context = CurrentItemContext.context();
      boolean left = context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND || context == ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
      return HeldEntityContext.holderId() * 2 + (left ? 1 : 0);
   }

   /** 世界物品（holder<0，如展示框/掉落）逐条追加；同一持有者的手持按 holder 去重，只留最新一份。 */
   private static void keepLatest(List<Entry> list, Entry entry, boolean world) {
      if (world && entry.holder() < 0) {
         list.add(entry);
      } else {
         for (int index = 0; index < list.size(); ++index) {
            if (list.get(index).holder() == entry.holder()) {
               list.set(index, entry);
               return;
            }
         }
         list.add(entry);
      }
   }

   /**
    * 画家排序键（越大越远）：相机眼位到「物品持有者」世界坐标的平方距离。
    *
    * <p><b>绝不能用提交期的 PoseStack 平移</b>：26.2 提交管线传进 {@code submitItem} 的是模型本地矩阵、平移恒为
    * {@code 0,0,0}（实测日志里十几条记录全是 {@code world=0.00,0.00,0.00}），乘任何 model-view 都得 0 → 排序退化成
    * 提交顺序（实体先、方块实体后），远处展示框的本体重绘就会盖掉近处手持环的外沿。改用提交时就拿得到的
    * {@code ItemOwner} 世界坐标：展示框 / 掉落的 owner 就是框实体 / 物品实体，手持是持有者实体。
    *
    * <p>取不到 owner 的条目按「最远」处理（最先画）：宁可它被别的东西盖，也不让它去盖近处已经画好的环。
    */
   private static double viewDepth() {
      return viewDepth(HeldEntityContext.origin());
   }

   /** 同上，但原点由调用方当场给出（实体通道提交的投掷三叉戟没有持有者状态可读）。 */
   private static double viewDepth(@Nullable Vec3 origin) {
      if (origin == null) {
         return Double.MAX_VALUE;
      }
      return Minecraft.getInstance().gameRenderer.mainCamera().position().distanceToSqr(origin);
   }

   /**
    * 世界表：画家顺序重放，光影模式决定要不要推深度偏置与用哪一格矩阵配方。
    *
    * <p>开光影只重放 {@link #PENDING}（链尾）；自己第三人称手持那份已在链前由 {@link #drawHeldInPlace} 落完，
    * 不能再在这里落第二遍（链尾的满亮原始色会盖掉链前那份吃了 bloom / tonemap 的颜色）。关光影无链前 /
    * 链尾之分，两张表在同一时机合成<b>一份</b>画家顺序重放，否则手持与展示框重叠时「近者的环晚于远者的
    * 本体」这条不变量会被拆散。
    */
   public static void drawWorld(PassMode mode) {
      if (mode == PassMode.NO_SHADER) {
         MERGED.clear();
         MERGED.addAll(PENDING);
         MERGED.addAll(HELD_PENDING);
         drawListOrdered(MERGED, mode, PassView.THIRD_PERSON);
         PENDING.clear();
         HELD_PENDING.clear();
      } else {
         drawListOrdered(PENDING, mode, PassView.THIRD_PERSON);
      }
   }

   /**
    * 开光影链前：本地玩家自己第三人称手持的那件物品，当场写进 G-buffer（时机与注入点见
    * {@code WithShaderPass#drawHeldInChain}）。
    */
   public static void drawHeldInPlace(PassMode mode) {
      drawListOrdered(HELD_PENDING, mode, PassView.HELD_IN_WORLD);
   }

   /** 手部表：两条通道都在<b>采集它的那次手部绘制同一通道内</b>当场重放（环 + 本体）。 */
   public static void drawHandInPlace(PassMode mode) {
      drawListOrdered(HAND_PENDING, mode, PassView.FIRST_PERSON);
   }

   public static void clearHand() {
      HAND_PENDING.clear();
   }

   /** 单条记录自成一次提交：链尾重放按远近交错时用它，使近者的环能排在远者的本体之后。 */
   public static void drawHull(Entry entry, RenderType renderType) {
      ImmediateGeometry.draw(renderType, DefaultVertexFormat.POSITION_COLOR, (b) -> emitHulls(b, entry));
   }

   /** 单条记录的本体重绘（+ 按需补流光），供交错重放使用。 */
   public static void drawBody(Entry entry, boolean drawGlint, boolean fullbright) {
      drawItem(entry, drawGlint, fullbright);
   }

   /**
    * 开光影链尾专用：用<b>屏幕拷贝</b>取回光影已经合成好的本体像素，替掉旧的满亮重绘 + 自绘流光。
    *
    * <p>几何、矩阵、深度语义与 {@link #drawBody} 同一套（同一批 quad、同一份 0.02 偏置、GEQUAL），唯一区别是
    * 像素来源：fragment 逐像素采 {@code ScreenCopyStage} 在画环前 blit 的那一帧。于是本体连光照、tonemap
    * 带光影自己画的流光一起原样保留——第三人称的物品颜色与第一人称同源（都出自光影链），而描边环仍是链尾
    * 直出原始色，一步不进光影（B10：环进 G-buffer 会被 bloom / TAA 糊掉）。拷贝不可用时回退旧配方。
    */
   public static void drawBodyFromScreen(Entry entry) {
      if (entry.itemQuads() == null || entry.itemQuads().isEmpty()) {
         return;
      }
      // 盔甲手持件保持原版渲染（与 drawItem 同一条旧规则），这里不画任何东西。
      if (OutlineStyle.isArmorItem(entry.stack()) && entry.context() != ItemDisplayContext.FIXED) {
         return;
      }
      if (!ScreenCopyStage.isReady()) {
         drawItem(entry, true, glowFullbright(entry));
         return;
      }
      // 遮罩要采 quad 自己那张图集，故按图集分组（与 drawItem 开光影流光分支同一做法，最多两张）。
      Map<Identifier, List<BakedQuad>> quadsByAtlas = new LinkedHashMap<>();
      for (BakedQuad quad : entry.itemQuads()) {
         quadsByAtlas.computeIfAbsent(quad.materialInfo().sprite().atlasLocation(), (ignored) -> new ArrayList<>()).add(quad);
      }
      PoseStack.Pose itemPose = entry.itemPose().copy();
      for (Map.Entry<Identifier, List<BakedQuad>> group : quadsByAtlas.entrySet()) {
         ImmediateGeometry.draw(BodyScreenCopyRenderTypes.bodyCopy(group.getKey()), DefaultVertexFormat.ENTITY, (builder) -> {
            QuadInstance instance = new QuadInstance();
            for (BakedQuad quad : group.getValue()) {
               builder.putBakedQuad(itemPose, quad, instance);
            }
         });
      }
   }

   /** 链尾世界表是否有待重放条目：{@code WithShaderPass} 据此决定要不要做屏幕拷贝。 */
   public static boolean hasWorldPending() {
      return !PENDING.isEmpty();
   }

   /**
    * 把这条记录的环带按「只写深度、不写颜色」再走一遍，补上环本来该有的那份深度（开光影 · 链前那两格）。
    *
    * <p>环自己必须保持不写深度（写了本体重绘就抠不掉内半个带宽、描边退化成实心片），但链尾的世界重绘要靠
    * 主深度判断遮挡 —— 这里补上的就是「环本来该有的那份深度」，于是身后更远的展示框不会再把手环涂掉，
    * 而真比环更近的几何（那些像素的环本来就没画出来）仍保持原样。记号不带光影包的 TAA 抖动，与彩色环差
    * ≤1px；多出的悬垂像素由光影侧复位成真空天空，否则就是贴天空那圈黑边（{@code BUGS.md} B9）。
    *
    * <p>绑定方式按时机分两路：手部通道与链尾走 {@link HandDepthMark#stamp}（临时重绑主 color+depth），链前
    * 当场走 {@link HandDepthMark#stampIntoCurrentTarget}（不能重绑，理由见该方法注释）。
    */
   private static void markRingDepth(Entry entry, PassView view) {
      Runnable geometry = () -> drawHull(entry, OutlineHullRenderTypes.handDepthMark());
      if (view == PassView.HELD_IN_WORLD) {
         HandDepthMark.stampIntoCurrentTarget(geometry);
      } else {
         HandDepthMark.stamp(geometry);
      }
   }

   public static boolean hasBodyCover(Entry entry) {
      return entry.itemQuads() != null && !entry.itemQuads().isEmpty()
          && (!OutlineStyle.isArmorItem(entry.stack()) || entry.context() == ItemDisplayContext.FIXED);
   }

   /**
    * 本体重绘是否满亮发光：只给带附魔流光的物品。白名单里“无视附魔”的普通物品（如无附魔的不死图腾）用真实
    * 光照重绘——否则满亮本体与同色系环糊成一片，淡黄环贴在淡黄头上分不出界线，轮廓看起来“厚了一圈”。
    */
   public static boolean glowFullbright(Entry entry) {
      return entry.stack().hasFoil() || !OutlineStyle.isGeneral(entry.stack());
   }

   /**
    * 画家顺序重放：一条记录自成一段「环 → 满亮本体重绘(+补流光)」，按相机纵深「远 → 近」逐条交错。
    *
    * <p>必须逐条交错，不能「整批环 → 整批本体」：环不写深度，它外沿那一圈像素在深度缓冲里存的是背景 / 更远物体，
    * 更远那条记录的不透明本体后画就能通过 GEQUAL（等值也过）把那一圈涂掉 → 重叠处近处的轮廓被啃。
    * 交错后两个方向都对：近者的环晚于远者的本体 → 近环完整；远者的环早于近者的本体 → 该被挡时仍被挡。
    *
    * <p>三段配方不拆（B8）：{@code biasToCamera} 把<b>本条的环与本体</b>一起朝相机推 0.02 格——那是链尾（第三
    * 人称）的补救：链尾重放的本体不带光影的逐帧顶点抖动，与周围带抖动的剪影逐帧交替胜出。而第一人称手表
    * 落在本帧的延迟链之<b>前</b>、与本体共用同一份抖动，不需要也不应该推（推了反而使环与本体错开）。
    *
    * <p>开光影 · 链前那两格（第一人称手、自己第三人称手持）多一步 {@link #markRingDepth}：环进的是链<b>前</b>
    * 的 G-buffer，而世界物品（展示框等）的环与本体重绘进的是链<b>后</b>的主缓冲，环又不写深度 → 链尾会把
    * 重叠处那段手环啃掉（与展示框附魔物品重叠处轮廓消失的老 bug）。机制与判据选择见 {@link HandDepthMark}。
    */
   private static void drawListOrdered(List<Entry> entries, PassMode mode, PassView view) {
      if (entries.isEmpty()) {
         return;
      }
      boolean biasToCamera = mode == PassMode.SHADER && view == PassView.THIRD_PERSON;
      boolean markDepth = mode == PassMode.SHADER && (view == PassView.FIRST_PERSON || view == PassView.HELD_IN_WORLD);
      Entry previous = null;
      for (Entry entry : ordered(entries)) {
         // 同一物品的多层提交（26.2 盔甲 = 基础层 + trim 层，每层各触发一次 submitItem/capture）会生成多条
         // 同 holder 同 stack 的记录：环只画第一层一次，本体重绘逐层进行（trim 层重绘盖在基础层上、锻造纹饰
         // 保留），否则环被半透明叠加两次变深变实，与单层工具不一致。两层 viewDepth 相同，排序稳定故相邻。
         // 判据三项：同 holder、同物品、同提交位姿（pose 平移逐位相同）——多层提交发生在同一 submit 调用
         // 序列里，两层 pose 完全相同；而两个同种物品的独立掉落物位置不同、pose 平移必然不同，不会误跳过环。
         boolean sameItem = previous != null && previous.holder() == entry.holder() && ItemStack.matches(previous.stack(), entry.stack())
             && previous.itemPose() != null && entry.itemPose() != null && sameTranslation(previous.itemPose().pose(), entry.itemPose().pose());
         // 开光影链尾：环与本体一起推近 0.02 格（细节见方法注释）。掠射角下 1px 环带压在 TAA 逐帧抖动的本体
         // 剪影上，不推就逐帧「画/不画」翻转（发光展示框环闪烁的根因）；剪影内的环带随后被不透明本体重绘
         // 盖掉。盾牌/三叉戟现在也走逐面通道（向内只吃 FACE_INSET 那一丝，没有需要盖回的内半带宽），推的
         // 语义与立体工具完全一致，观感也与关光影一致。
         if (biasToCamera) {
            OutlineChainTail.pushDepthBiasToCamera();
         }
         CellMatrix.paint(mode, view, entry.category(), entry, sameItem);
         if (biasToCamera) {
            OutlineChainTail.popDepthBias();
         }
         // 环与本体的颜色都已落定后再补深度记号：用的还是同一份环几何与同一套当时 live 的矩阵（只差光影包的
         // 那份亚像素抖动，错位与补救见 HandDepthMark）。
         if (markDepth) {
            markRingDepth(entry, view);
         }
         previous = entry;
      }
      entries.clear();
   }

   /** 两条记录是否同一提交位姿：只比平移分量（多层提交的 pose 逐位相同；独立实体位置不同）。 */
   private static boolean sameTranslation(Matrix4f a, Matrix4f b) {
      return a.m30() == b.m30() && a.m31() == b.m31() && a.m32() == b.m32();
   }

   /** 排序到复用的 {@link #SORTED} 上；调用方须一次性消费完，不要嵌套调用（缓冲共用）。 */
   private static List<Entry> ordered(List<Entry> entries) {
      SORTED.clear();
      SORTED.addAll(entries);
      SORTED.sort(FAR_TO_NEAR);
      return SORTED;
   }

   /**
    * 把一条记录的环带写进 consumer。全不透明：第一人称与第三人称、开光影与关光影统一（第一人称开光影走
    * gbuffers_basic，alpha&lt;0.9 会被 fixup_translucent 压成 ×0.25，本来也必须全不透明）。
    *
    * <p><b>不做任何朝向剔除</b>：开关光影画的是同一份几何、走同一条管线，环的可见性只由深度决定。
    * 早先按“面法线是否背对相机”剔环带，是为了补救“环也被推近 0.02 格”带来的背面环带前漏；投影到正面时
    * 这类环带恰恰表现为剑柄上的横向线条。如今环与本体一起推（Q1），而 N 段并集剪影下剪影内部零条带、
    * 没有可顶前的内带（L 段顾虑随 N 落地消失），这条剔除判据（掠射时法线 z 贴 0 逐帧翻转）反而成了闪烁源，
    * 故整段删除。
    */
   private static void emitHulls(VertexConsumer consumer, Entry entry) {
      int color = OutlineColor.colorAt(Feature.HELD, entry.stack());
      PoseStack.Pose pose = entry.outlinePose();
      for (OutlineHull q : entry.outlineQuads()) {
         OutlineGeometry.box(consumer, pose, color, q);
      }
   }

   /**
    * 把本体不透明重绘盖在描边环的空心中心上：ENTITY 顶点、全亮、按 tint 上色；{@code drawGlint} 为真时再补画原版流光。
    *
    * <p>补画的这层流光必须同样受“原版附魔”开关门控：ItemFeatureRendererMixin 关开关时已取消了原版
    * {@code prepareFoilSubmit}，若这里不判 {@link OutlineStyle#glintEnabledFor} 就会在帧末把流光又重放回来，表现为
    * 工具“关了原版附魔仍残留一层流光”（盔甲件在上方已整段跳过，故不受影响）。
    */
   private static void drawItem(Entry entry, boolean drawGlint, boolean fullbright) {
      if (entry.itemQuads() == null || entry.itemQuads().isEmpty()) {
         return;
      }

      // 盔甲件（含马铠/狼铠/鹦鹉螺铠等 body 槽）在手持/掉落里保持跳过本体重绘：它们原样保留原版的
      // 锻造纹饰+附魔流光渲染。展示框（FIXED）例外：用户要求盔甲在展示框与工具同观感（满亮本体重绘+自绘
      // 流光），而 26.2 盔甲是基础层+trim 层两条记录（见 drawListOrdered 的 sameItem 合并），逐层重绘后
      // trim 仍盖在基础层上、纹饰不丢，glint 只由基础层（foilType=GLINT）补画一次。
      if (OutlineStyle.isArmorItem(entry.stack()) && entry.context() != ItemDisplayContext.FIXED) {
         return;
      }

      PoseStack.Pose itemPose = entry.itemPose().copy();
      List<BakedQuad> quads = entry.itemQuads();

      Map<RenderType, List<BakedQuad>> quadsByType = new LinkedHashMap<>();
      for (BakedQuad quad : quads) {
         quadsByType.computeIfAbsent(quad.materialInfo().itemRenderType(), (ignored) -> new ArrayList<>()).add(quad);
      }
      for (Map.Entry<RenderType, List<BakedQuad>> group : quadsByType.entrySet()) {
         String key = entry.stack().getItem() + "|" + entry.context() + "|" + group.getKey();
         if (DIAG_BODY_TYPES.add(key)) {
            System.out.println("[OutlineDebug] drawItem body: item=" + entry.stack().getItem()
                + " context=" + entry.context() + " renderType=" + group.getKey()
                + " quads=" + group.getValue().size() + " fullbright=" + fullbright);
         }
      }

      // tint 与本次重绘的全部 quad 共享，取一次就够（之前在逐 quad 的循环里反复读记录字段）。
      int[] tints = entry.tintLayers();

      // 本体光照：满亮只保留给带附魔流光的物品（链尾重放，开关光影同款）——重放在链尾，不会再被
      // bloom/ACES 二次加工，旧时“满亮叠 bloom 洗淡”的问题不存在。白名单里无视附魔的普通物品（无附魔
      // 图腾等）用真实光照重绘，否则满亮本体与同色系环糊成一片、轮廓被“撑厚”。仅第一人称光影旧方案
      // （链前）用真实光照，让本体参与延迟着色、与周围光影世界融合。
      int bodyLight = fullbright ? OutlineStyle.FULLBRIGHT_LIGHT : entry.light();

      for (Map.Entry<RenderType, List<BakedQuad>> group : quadsByType.entrySet()) {
         ImmediateGeometry.draw(group.getKey(), DefaultVertexFormat.ENTITY, (itemBuilder) -> {
            QuadInstance instance = new QuadInstance();
            instance.setLightCoords(bodyLight);
            instance.setOverlayCoords(entry.overlay());
            for (BakedQuad quad : group.getValue()) {
               int tintIndex = quad.materialInfo().tintIndex();
               instance.setColor(tintIndex >= 0 && tints != null && tintIndex < tints.length ? tints[tintIndex] : -1);
               itemBuilder.putBakedQuad(itemPose, quad, instance);
            }
         });
      }

      if (drawGlint && OutlineStyle.glintEnabledFor(entry.stack()) && entry.foilType() != null && entry.foilType() != FoilType.NONE) {
         if (IrisCompat.isShaderPackInUse()) {
            // 开光影改用自绘流光层（遮罩＝物品贴图 alpha，见 OutlineGlintRenderTypes）：原版那层靠“深度与本体
            // 逐位相等”遮形状，而光影下本体与流光分属两个 program，掠射角必然对不上 → 流光整片忽有忽无。
            // 遮罩要采物品自己那张图集，故按图集分组各画一次。
            Map<Identifier, List<BakedQuad>> quadsByAtlas = new LinkedHashMap<>();
            for (BakedQuad quad : quads) {
               quadsByAtlas.computeIfAbsent(quad.materialInfo().sprite().atlasLocation(), (ignored) -> new ArrayList<>()).add(quad);
            }
            for (Map.Entry<Identifier, List<BakedQuad>> group : quadsByAtlas.entrySet()) {
               drawGlint(OutlineGlintRenderTypes.itemGlint(group.getKey()), group.getValue(), itemPose, entry, bodyLight);
            }
         } else {
            // 关光影下本体与流光走同一条 vanilla 变换，深度逐位相同，原版管线本身就是稳的，不必换。
            drawGlint(RenderTypes.glint(), quads, itemPose, entry, bodyLight);
         }
      }
   }

   /**
    * 画一层流光。仍留在本体重绘那一段朝相机的偏置里：换成自绘层后遮罩已不依赖深度相等，但深度测试还在用，
    * 与本体重绘共偏置才不会刚写进深度缓冲的本体把自己那层流光剔掉。
    */
   private static void drawGlint(RenderType renderType, List<BakedQuad> quads, PoseStack.Pose itemPose, Entry entry, int bodyLight) {
      ImmediateGeometry.draw(renderType, DefaultVertexFormat.POSITION_TEX, (glintBuilder) -> {
         QuadInstance glintInstance = new QuadInstance();
         glintInstance.setLightCoords(bodyLight);
         glintInstance.setOverlayCoords(entry.overlay());
         for (BakedQuad quad : quads) {
            glintBuilder.putBakedQuad(itemPose, quad, glintInstance);
         }
      });
   }

   public record Entry(
      PoseStack.Pose outlinePose, List<OutlineHull> outlineQuads, ItemStack stack, PoseStack.@Nullable Pose itemPose,
      @Nullable List<BakedQuad> itemQuads, @Nullable int[] tintLayers, int light, int overlay,
      @Nullable FoilType foilType, int holder, double viewDepth, ItemDisplayContext context,
      OutlineCategory category
   ) {
   }
}