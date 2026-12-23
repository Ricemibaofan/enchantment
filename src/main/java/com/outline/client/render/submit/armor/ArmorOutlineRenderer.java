package com.outline.client.render.submit.armor;

import com.mojang.blaze3d.vertex.PoseStack;
import com.outline.client.config.OutlineConfig;
import com.outline.client.render.common.stage.IrisCompat;
import com.outline.client.render.common.color.OutlineColor;
import com.outline.client.render.common.color.OutlineColor.Feature;
import com.outline.client.geometry.common.OutlineGeometry;
import com.outline.client.geometry.armor.ArmorModelThickener;
import com.outline.client.render.common.pipeline.ArmorGlintRenderTypes;
import com.outline.client.render.common.pipeline.ArmorOutlineRenderTypes;
import com.outline.client.render.common.rule.OutlineStyle;
import com.outline.duck.ModelPartAccessor;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.HappyGhastRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.entity.state.WolfRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/** 为穿戴的附魔盔甲描一圈纯色细 rim；本体自身的附魔流光仍交给原版盔甲 glint 层（见 EquipmentLayerRendererMixin）。 */
public final class ArmorOutlineRenderer {
   // 描边时序：“先把整套描边壳一次性画完，再让所有本体重画盖在上面”。
   // 描边壳不再用“逐件细环”（那会留下“邻件细环压在本件身体上→擦=重叠消失、不擦=凸起”的所有权死结），
   // 而是用“沿 alpha 剪影向外胀 offset 的填充体”（见 ArmorModelThickener#Silhouette#FILL）：四件填充体在空间上并成一个 blob，
   // 本体重画（不写深度的壳在上、本体 opaque 在上）盖掉所有本体区域，只剩 (四件并集膨胀) − (四件本体) = 整套最外圈。
   // 因为不存在“逐件细环”，就没有“该擦还是该留”的歧义：内部接缝被本体盖掉（融合、无凸起），最外圈在所有本体之外、本体盖不到（重叠不消失、任何角度成立）。
   // 单件时它退化成和从前一样宽的 offset 描边，效果不变。开不开光影走同一套（玩家与盔甲架完全一致，见 submitArmorOutline）。
   // 描边壳不写深度；Iris 下要留在实体通道内，所以用我们自己的管线 + ENTITIES_CUTOUT 通道。
   private static final int EARLY_RIM_ORDER = -9124657;
   private static final int LATE_RIM_ORDER = 9124657;
   // 两套（两个实体）盔甲在屏幕上重叠时，本体重画用的若还是全局同一档，靠后套的重画会漏擦到靠前套的描边壳 → 靠前套外轮廓被吞。
   // 解法：按“同一实体”分组分窗——用实体世界坐标 x/y/z 判定同一套（同套四件坐标完全相同，跨套不同），给每套一个独立 order 窗口；
   // 窗口按“到相机的距离”排序：靠后套（远）整窗先画、靠前套（近）整窗后画。靠前套的描边壳在自己窗口里、而靠后套的“本体重画”
   // 排在更早窗口，根本碰不到它 → 靠前套外轮廓完整；靠前套本体重画盖住靠后套 = 正常 3D 遮挡。
   // 注意：renderLayers 给的 PoseStack 是模型本地矩阵（平移为 0），拿不到相机距离；故必须从 state(EntityRenderState) 的 x/y/z 算。
   /** 距离分桶粒度（格/block）：小于此且不同的两套会落进同一窗口（退回旧的共享档行为，此场景极罕见）。 */
   private static final float RIM_WINDOW_RES = 0.5F;
   /**
    * 每个描边窗口占用的连续 order 档数。窗口内四档依次留给：描边壳（rimBase）、本体重画（rimBase+1）、原版附魔流光补画
    * （rimBase+2）、锻造纹饰补画（rimBase+3）——后三者顺序刻意对齐原版 renderLayers 的层级（本体→glint→纹饰），
    * 使补画后流光在本体之上、纹饰又在流光之上，与不打轮廓时的观感一致。
    * 之所以要分档：本体重画、流光补画、纹饰补画三者的 RenderType 各不相同（armorCutoutNoCull(盔甲贴图) /
    * armorEntityGlint / armorCutoutNoCull(armor_trims 图集)），一旦落进同一 order 桶，SimpleFeatureRenderPhase 会按
    * batchKey 拆进同一个 {@code batches} HashMap、flush 时按 HashMap 迭代顺序画（非插入序、非我们的整数 order），
    * 于是本体可能排在流光/纹饰之后把它们盖掉。各占独立一档，靠桶间全局排序硬性保证“本体先、流光次、纹饰后”。
    * 第五档留空作窗口间隙：下一（更近）窗口的壳落在 rimBase+5，近处仍正确遮挡远处流光与纹饰。
    */
   private static final int RIM_WINDOW_STRIDE = 5;
   /** 窗口档数上限：order 跨度 = RIM_WINDOW_STRIDE*RIM_WINDOW_MAX，须小于与深度补层 LATE_RIM_DEPTH_ORDER 的间隙。 */
   private static final int RIM_WINDOW_MAX = 250;
   /** 本体重画相对窗口基址的偏移档。 */
   private static final int RIM_BODY_SLOT = 1;
   /** 原版附魔流光补画相对窗口基址的偏移档（必须晚于 {@link #RIM_BODY_SLOT}，让流光照样回到被本体重画盖掉的盔甲上）。 */
   private static final int RIM_GLINT_SLOT = 2;
   /** 锻造纹饰补画相对窗口基址的偏移档（必须晚于 {@link #RIM_GLINT_SLOT}，与本体/流光分处不同 order 桶）。 */
   private static final int RIM_TRIM_SLOT = 3;
   /**
    * 深度补层必须排在<b>所有</b>盔甲件的颜色绘制与本体重画之后，而不是赶在描边前面。试过把预留提到描边之前（想先在缓冲里
    * 替 rim 顶出位置、又让脸部开口内深度连续）：整片填实当场回来——只要壳写过的深度先于本体重画，重画（LESS_OR_EQUAL）
    * 就在壳与本体重叠的像素上输给预留层，抠环失效。order 是全局排序，把补层压到整段远近窗口(+2..+SPAN+1)之后再留一段间隙即可。
    * 间隙内不得再插入其他轮廓提交。
    */
   private static final int LATE_RIM_DEPTH_ORDER = LATE_RIM_ORDER + 2000;

   private ArmorOutlineRenderer() {
   }

   private static boolean armorShouldOutline(ItemStack stack) {
      // 不跳过手部阶段：装了第一人称身体模组（如 Punchy）时，穿戴盔甲（含胸甲袖子）会在 submitHandsWithItems 里
      // 经 EquipmentLayerRenderer.renderLayers 绘制，这个钩子对第一人称同样触发。让它跑，第一人称袖子也有描边；
      // 定位不变，因为壳仍基于第一人称手臂已摆好的 renderLayers PoseStack 构建。
      return OutlineConfig.INSTANCE.armorEnabled
          && !IrisCompat.isShadowPass()
          && !stack.isEmpty()
          && EnchantmentHelper.hasAnyEnchantments(stack);
   }

   /** 描边宽度（模型像素）：盔甲厚度滑杆的值直接作为逐 cube 的外扩量。 */
   private static float armorOutlineOffset(ItemStack stack) {
      return OutlineColor.thicknessPixels(Feature.ARMOR, stack);
   }

   public static <S> void submitArmorOutline(SubmitNodeCollector collector, PoseStack poseStack, ItemStack stack,
                                             Model<? super S> model, S state, Identifier armorTexture,
                                             RenderType bodyRenderType, int light, int overlay, int tintColor,
                                             @Nullable TextureAtlasSprite sprite, int outlineColorFlag,
                                             @Nullable ModelFeatureRenderer.CrumblingOverlay crumblingOverlay) {
      if (!armorShouldOutline(stack)) {
         return;
      }
      // 建几何前先冻结动画姿态：收集器本帧 flush 时会用陈旧 state 重跑 setupAnim，否则放大的 rim 会被拉回静止姿态。
      model.setupAnim(state);
      int color = OutlineColor.colorAt(Feature.ARMOR, stack);
      Identifier texture = armorTexture != null ? armorTexture : OutlineGeometry.WHITE_TEXTURE;
      float offset = armorOutlineOffset(stack);
      PoseStack posed = new PoseStack();
      posed.last().pose().set(poseStack.last().pose());
      posed.last().normal().set(poseStack.last().normal());

      // 两种描边几何，按佩戴者类型择一（经收集器提交，与本体同一套变换，不存在矩阵错位）：
      //  1) 人形佩戴者（玩家、盔甲架、僵尸等）一律走 FILL——沿贴图 alpha 剪影填成向外胀 offset 的实体面，四件空间上并成一个 blob；
      //     落在本体像素上的那部分靠随后的本体重画抹回（实体 cutout 层不写深度，只能用颜色覆盖），只剩
      //     (并集膨胀) − (并集本体) = 整套盔甲的最外圈。压在甲片上的内侧线（接缝、腋下、领口、贴图开口那一圈）全部被藏掉，
      //     所以“只留最外圈”这件事对玩家和盔甲架是同一套几何、同一套时序，开不开光影都一样。
      //  2) 四足等非人形实体（马、狼、乐魂挽具等）走 OUTER（只追最外轮廓）：它们的盔甲本体是一整块带镂空的大平面盒——FILL 会把 offset
      //     胀进镂空里糊成实心 blob；OUTER 先把与边界连通的空格泛洪为“外部”，只在“实心→外部”的边上出条，于是只留最外圈细环。
      //     [教训] 曾试“模型几何反壳 HULL”（每个 cube 胀成实心盒）→马/狼/乐魂全糊成大色块：因为盔甲可见形状由贴图 alpha 决定、
      //     盒子比实际画出的盔甲大一圈，胀盒描的是“盒子”不是“盔甲”。故必须按 alpha 剪影描（FILL/OUTER），几何胀盒对盔甲不成立。
      boolean fillHumanoid = state instanceof HumanoidRenderState;
      RenderType shellType = ArmorOutlineRenderTypes.armorOutline(OutlineGeometry.WHITE_TEXTURE);
      // 人形佩戴者走 FILL（填充体+本体重画抠环），四件并成一个 blob 只剩最外圈；
      // 非人形（马/狼等带镂空甲片）走 OUTER 只追最外轮廓，避免镂空被胀成实心。
      ArmorModelThickener.Silhouette silhouette = fillHumanoid
          ? ArmorModelThickener.Silhouette.FILL
          : ArmorModelThickener.Silhouette.OUTER;
      Model<Object> shell = ArmorModelThickener.thicken(model, id -> shellType, offset, texture, posed.last().pose(), silhouette, skipPartNames(state, model), false);
      // 本套所属实体的 order 窗口基址：按实体世界坐标到相机的距离定档（近的档高、最后画），使靠后套的重画排在靠前套的描边壳之前、够不着它。
      // 同套四件的世界坐标完全相同 → 距离相同 → 必落同一窗口，窗口内仍是“先画完四件壳、再重画本体”的填充并集融合。
      int rimBase = rimWindowBase(state);
      // 乐魂挽具是“贴身的单件方盒”（与乐魂本体几乎共面、整件只有 EMF_body 一个 cube），它的盒棱就是剪影。
      // OUTER 薄条沿 alpha 边界向外胀，但其中靠本体这一半会落在相邻面的本体重画足迹里被盖掉——于是“顶边有、
      // 底边/竖棱缺”（顶面贴图全透明，没有本体重画来盖）。这件必须反过来：先本体重画、再把描边壳画在其后，
      // 只靠深度测试剔掉背面（rim 在本体之后、不再被同件本体重画砸掉）。马/狼的甲片比本体大、接缝不是剪影，
      // 仍保持“先壳后本体”的抠环顺序，否则内部接缝会自动多出一圈线。
      boolean rimAfterBody = state instanceof HappyGhastRenderState;
      int shellOrder = rimAfterBody ? rimBase + RIM_BODY_SLOT : rimBase;
      int bodyOrder = rimAfterBody ? rimBase : rimBase + RIM_BODY_SLOT;
      // 1) 描边壳提交在本套窗口的偶数档：该套四件壳（填充体）作为整体先画完。
      collector.order(shellOrder).submitModel(shell, state, posed, shellType, OutlineStyle.FULLBRIGHT_LIGHT, OverlayTexture.NO_OVERLAY, color, null, 0, null);
      // 2) 本体重画提交在其后一档 rimBase+RIM_BODY_SLOT：把落在本套本体上的描边内部盖掉，只剩本套并集最外圈
      //    ——这正是“隐藏内侧轮廓”的手段（各甲片重叠处的内线靠这次不透明本体重绘抹掉）。跨套遮挡由窗口远近保证。
      collector.order(bodyOrder).submitModel(model, state, posed, bodyRenderType, light, overlay, tintColor, sprite, outlineColorFlag, crumblingOverlay);
      // 头盔面部开口那一圈在 FILL 里根本不存在（填充体只沿剪影外胀，开口是空心），所以不再需要“把那圈挪出实体通道”的帧末重放：
      // 重放用的 model→eye 矩阵是 renderLayers 给的“模型本地矩阵”（不含实体缩放/平移），走收集器的描边壳/本体会由实体
      // 渲染阶段补上实体变换而贴合玩家，但帧末 drawImmediate 直接拿它在世界视图下画 → 被放大 16 倍并锚在世界原点，
      // 表现为“以玩家为中心放射的巨大漂浮方框”。按既定设计，不重放：既避免实体通道里的黑圈，也避免漂浮。
      // 【深度补层·只在关光影时提交（与旧版 jar 逐字节对齐，实测 2026-11-06 对照：旧版开光影不写这层、流光不断；
      // 当前版一律提交→开光影也断）】色壳自身始终不写深度（否则紧随的本体重画抠环
      // 会被它挡掉→人形糊成实心 blob，与开不开光影无关）。但色壳不写深度 ⇒ rim 那圈外溢像素在深度缓冲里是空的：
      // 其后画的水面/后方物体会盖上来；开光影下玩家皮肤走半透明层（colortex13）也会糊到没有深度的 rim 上，
      // 表现为「轮廓与玩家重叠处变透」；链尾重放的展示框物品同理把环吞掉。
      // 【为什么补层不能复用色壳那份几何（recessDepth=false）】色壳朝眼睛方向胀了 offset，必须保留（rim 不能输给
      // 背景深度）；但拿它写深度会把本体像素垫成比本体表面更近的前表面：photon 的 c1_blend_layers 对 colortex16
      // 流光记录做遮挡复核 glint_is_occluded(glint.a=1-记录深度, front_1mz=1-前表面深度)，本体表面那笔流光遂被判
      // 成被遮挡而丢弃：盔甲 FILL 壳盖全身→流光整片消失；工具 OUTER 只有边缘细条→一片一片（实测）。
      // 故补层用 barCube 的 recessDepth=true 变体：薄片整体退到本体表面平面之后（z∈[-0.02,-0.01]）——本体像素上补层
      // 必输于已有本体深度、被深度测试剪剔，复核根本看不到它，从构造上消灭误判（曾试贴平 z=0：合成顶点的 1-ulp
      // 舍入差在近相机处被当成“更近”，流光又片状丢失）；rim 条带像素（本体足迹外）仍写入近似表面平面，照样顶住
      // 玩家皮肤半透明层。XY 足迹与色层逐像素相同（只挤深度不挤外形）。
      // 【开光影为什么不提交】上述“复核误判”只关光影成立；开光影时这层的 GTOE+写深度会插进光影自己的深度链，
      // 把甲片交接处的缓冲深度改写成壳平面那档——原版与补画的 armorEntityGlint 都是 EQUAL 判据，接缝像素从此
      // 逐位不相等→流光成片断裂（实测：旧版 jar 开光影跳过本层→不断，当前版提交→断）。“rim 天地交界被盖”的
      // 开光影救法属于光影包侧（material 200 协议/TAA 保护，见 photon_work），不该靠这层硬写。
      // 历史 B3/B4/I 的「开光影写深度→黑边」结论在旧架构（壳写 colortex1 真实材质 → d4 对壳自算阴影）下得出；
      // R 段回退后壳不写 colortex1，c1 按描边保护分支（material 198..202）整像素替换成壳色，无黑边。
      if (!IrisCompat.isShaderPackInUse()) {
         Model<Object> depthShell = ArmorModelThickener.thicken(model, id -> shellType, offset, texture, posed.last().pose(), silhouette, skipPartNames(state, model), true);
         collector.order(LATE_RIM_DEPTH_ORDER).submitModel(depthShell, state, posed,
             ArmorOutlineRenderTypes.armorOutlineDepth(OutlineGeometry.WHITE_TEXTURE), OutlineStyle.FULLBRIGHT_LIGHT, OverlayTexture.NO_OVERLAY, color, null, 0, null);
      }
   }

   /**
    * 该穿戴套的描边窗口基址：取实体世界坐标 state(EntityRenderState).x/y/z 与相机位置算出距离，近的（d 小）落到更大的 order（最后画）。
    * 同套四件共用同一实体坐标 → d 相同 → 同一窗口；两套坐标不同→距离差 ≥ RIM_WINDOW_RES 即分到不同窗口，实现“靠前套完整、靠后套正常遮挡”。
    */
   private static <S> int rimWindowBase(S state) {
      if (!(state instanceof EntityRenderState ers)) {
         return LATE_RIM_ORDER;
      }
      Vec3 cam = cameraPos();
      double dx = ers.x - cam.x;
      double dy = ers.y - cam.y;
      double dz = ers.z - cam.z;
      double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
      int idx = Double.isFinite(d) ? (int) Math.round(d / (double) RIM_WINDOW_RES) : RIM_WINDOW_MAX;
      if (idx < 0) {
         idx = 0;
      } else if (idx > RIM_WINDOW_MAX) {
         idx = RIM_WINDOW_MAX;
      }
      return LATE_RIM_ORDER + (RIM_WINDOW_MAX - idx) * RIM_WINDOW_STRIDE;
   }

   /** 非人形佩戴者（狼/马等四足）需<b>完全</b>丢弃自身描边几何的零件判据。
    *  <p>不按具体零件名写死（每个材质包的 CEM 命名都不一样），而是分两层自适应：
    *  <ol>
    *    <li><b>是否被 CEM 重建</b>：模型树里出现 {@code EMF_} 前缀的零件，就说明 EMF 按 jem 重建了整棵模型，
    *        真实几何全挂在 {@code EMF_*} 上；原版遗留零件要么是空壳，要么是与 CEM 头重叠的旧几何
    *        （两套一起描就是早期那圈错位乱线）。此时只描 {@code EMF_*}，其余一律丢弃。</li>
    *    <li><b>纯原版/普通重贴图包</b>：没有 CEM 零件，则一个不跳，原版狼铠的头部照常描边。</li>
    *  </ol>
    *  另外对狼叠一个与包无关的细节剔除：口鼻/眼睛这类贴在脸上的小盒（名字含 snout/eye/muzzle/tongue）
    *  不描，避免在狗脸上叠小圈。人形（玩家/盔甲架）不受本判据影响，仍走已验证的 FILL 路径。 */
   private static <S> Predicate<String> skipPartNames(S state, Model<?> model) {
      // 人形（玩家/盔甲架）走既有的已验证路径，不跳任何零件。
      if (state instanceof HumanoidRenderState) {
         return name -> false;
      }
      boolean cem = hasCemParts(model.root());
      boolean wolf = state instanceof WolfRenderState;
      return name -> (cem && !name.startsWith("EMF_"))
          || (wolf && (name.contains("snout") || name.contains("eye")
              || name.contains("muzzle") || name.contains("tongue")));
   }

   /** 模型树里是否出现 EMF 自建的 CEM 零件（{@code EMF_} 前缀）：出现即说明整棵树已由 jem 重建，
    *  原版零件只剩空壳/旧几何，不能再描。只认前缀不认具体名字，换任何材质包都成立。 */
   private static boolean hasCemParts(ModelPart part) {
      for (Map.Entry<String, ModelPart> entry : ((ModelPartAccessor) (Object) part).enchantment_outline$children().entrySet()) {
         if (entry.getKey().startsWith("EMF_")) {
            return true;
         }
         if (hasCemParts(entry.getValue())) {
            return true;
         }
      }
      return false;
   }

   private static Vec3 cameraPos() {
      Entity camera = Minecraft.getInstance().getCameraEntity();
      return camera != null ? camera.position() : Vec3.ZERO;
   }

   /**
    * 描边的“本体重画”（{@link #submitArmorOutline} 里排在 rimBase+1 的不透明 armorCutoutNoCull）晚于原版绘制，
    * 会把原版随后提交的锻造纹饰层（{@code Sheets.armorTrimsSheet}，在 renderLayers 的第三次 submitModel、普通实体 order）
    * 整个盖掉 —— 于是“附魔+锻造”的盔甲看起来像没锻造的原版。这里在同一个窗口、紧接本体重画之后再原样补提交一次那一层纹饰，
    * 纹饰便重新落回本体上；描边只胀在模型足迹之外，那一圈本就没有纹饰，故不受影响、样式也不被描边改变。
    */
   public static <S> void submitArmorTrimOverBody(SubmitNodeCollector collector, PoseStack poseStack, ItemStack stack,
                                                  Model<? super S> model, S state, RenderType trimRenderType, int light,
                                                  int overlay, int tintColor, @Nullable TextureAtlasSprite sprite,
                                                  int outlineColor, @Nullable ModelFeatureRenderer.CrumblingOverlay crumblingOverlay) {
      if (!armorShouldOutline(stack)) {
         return;
      }
      int rimBase = rimWindowBase(state);
      PoseStack posed = new PoseStack();
      posed.last().pose().set(poseStack.last().pose());
      posed.last().normal().set(poseStack.last().normal());
      // 本体重画占 rimBase+RIM_BODY_SLOT，纹饰补画必须落在<b>更晚的独立 order 桶</b> rimBase+RIM_TRIM_SLOT：两者 RenderType 不同，
      // 本体就可能盖掉纹饰。分桶后靠 order 桶间全局排序硬性保证纹饰画在本体之上。
      collector.order(rimBase + RIM_TRIM_SLOT).submitModel(model, state, posed, trimRenderType, light, overlay, tintColor, sprite, outlineColor, crumblingOverlay);
   }

   /**
    * 与 {@link #submitArmorTrimOverBody} 同理：描边的“本体重画”（rimBase+RIM_BODY_SLOT 的不透明 armorCutoutNoCull）晚于
    * 原版那层本体附魔流光（{@code RenderTypes.armorEntityGlint()}，普通实体 order），会把它整个盖掉——于是穿戴盔甲
    * 看起来没附魔微光。这里紧接本体重画之后（rimBase+RIM_GLINT_SLOT，晚于本体、早于纹饰）补画一层流光，
    * 流光便重新落回本体上。受 armorGlint 开关门控。
    *
    * <p>补画管线按是否开光影二选一（实测 2026-11-06 对照：旧版补画走原版 armorEntityGlint，开任何光影包都连续）：
    * <b>关光影</b>用 {@link ArmorGlintRenderTypes#armorEntityGlint} 自绘遮罩版——原版 EQUAL 遮罩要求“与本体写进的
    * 深度逐位相等”，在重画/补画路线的接缝处成片判失败（“流光片状、断在两面交接处”）；新管线把遮罩换成本件
    * layer 贴图的 alpha（与本体 cutout 同图同 UV 同阈值），深度只留 LESS_OR_EQUAL 遮挡判据（vsh 恒前推 1/1000 块
    * 抗 ulp 噪声）：接缝连续，真实遮挡仍正常剪剔。
    * <b>开光影</b>回退原版 armorEntityGlint——我们的自定义管线没有登记给 Iris（日志实锤：
    * “Missing program enchantment_outline:pipeline/armor_glint in override list”），光影包不会用它的流光程序
    * （colortex16 记录层 + 深度复核）接管理这笔补画，直通屏幕缓冲会绕开光影合成、断口复发；原版管线则是光影包
    * 认识的 key，补画落进 G-buffer、由包的流光复核处理，与旧版行为一致。
    */
   public static <S> void submitArmorGlintOverBody(SubmitNodeCollector collector, PoseStack poseStack, ItemStack stack,
                                                   Model<? super S> model, S state, @Nullable Identifier layerTexture, int light,
                                                   int overlay, @Nullable TextureAtlasSprite sprite,
                                                   int outlineColor, @Nullable ModelFeatureRenderer.CrumblingOverlay crumblingOverlay) {
      if (!armorShouldOutline(stack) || !OutlineConfig.INSTANCE.armorGlint) {
         return;
      }
      int rimBase = rimWindowBase(state);
      PoseStack posed = new PoseStack();
      posed.last().pose().set(poseStack.last().pose());
      posed.last().normal().set(poseStack.last().normal());
      RenderType glintRenderType = IrisCompat.isShaderPackInUse()
          ? RenderTypes.armorEntityGlint()
          : ArmorGlintRenderTypes.armorEntityGlint(
              layerTexture != null ? layerTexture : OutlineGeometry.WHITE_TEXTURE);
      collector.order(rimBase + RIM_GLINT_SLOT).submitModel(model, state, posed, glintRenderType, light, overlay, OutlineConfig.GLOW_TINT, sprite, outlineColor, crumblingOverlay);
   }

   /** Punchy 等第三方本体渲染器逐件用 armorCutoutNoCull+submitModelPart 画第一人称盔甲（不走 renderLayers）。
    *  <p>这里不再另起一套机制，而是与第三人称/盔甲架完全对齐：同一份 FILL 填充壳（沿贴图 alpha 剪影向外胀 offset）
    *  先用 {@link #EARLY_RIM_ORDER} 提交，紧接着 Punchy 自己那次本体提交（普通 order，必然更晚）把壳的内部挖掉，
    *  只剩最外圈——就是第三人称“先壳、后本体重画抠环”的同一套几何与同一套遮挡关系。 */
   public static void submitFirstPersonArmorOutline(SubmitNodeCollector collector, PoseStack poseStack, ItemStack stack,
                                                    ModelPart part, Identifier armorTexture) {
      if (!armorShouldOutline(stack) || part == null) {
         return;
      }
      int color = OutlineColor.colorAt(Feature.ARMOR, stack);
      Identifier texture = armorTexture != null ? armorTexture : OutlineGeometry.WHITE_TEXTURE;
      RenderType flat = ArmorOutlineRenderTypes.armorOutline(OutlineGeometry.WHITE_TEXTURE);
      Model<Object> shell = ArmorModelThickener.thickenPartToModel(part, id -> flat, armorOutlineOffset(stack), texture, poseStack.last().pose(), false, ArmorModelThickener.Silhouette.OUTER);
      // Punchy 用自有 duck 把第一人称袖甲的动画变换矩阵存在 ModelPart 上（非 x/y/z/rot 字段）。加粗克隆只烘焙了字段，故把该矩阵克隆过来，使轮廓锁在摆动的袖子上；Punchy duck 缺失或改名时静默跳过。
      copyPunchyExplicitTransform(part, shell.root());
      PoseStack posed = new PoseStack();
      posed.last().pose().set(poseStack.last().pose());
      posed.last().normal().set(poseStack.last().normal());
      collector.order(EARLY_RIM_ORDER).submitModel(shell, null, posed, flat, OutlineStyle.FULLBRIGHT_LIGHT, OverlayTexture.NO_OVERLAY, color, null, 0, null);
      // 不再给描边壳单独叠一层流光（第三人称的壳也不叠），也不再提交只写深度的补层：与盔甲架保持完全一致。
   }

   private static void copyPunchyExplicitTransform(ModelPart source, ModelPart target) {
      if (source == null || target == null || source == target) {
         return;
      }
      try {
         Object matrix = source.getClass().getMethod("punchy$getExplicitTransform").invoke(source);
         if (matrix instanceof Matrix4f live) {
            target.getClass().getMethod("punchy$setExplicitTransform", Matrix4f.class).invoke(target, new Matrix4f(live));
         }
      } catch (Throwable ignored) {
      }
   }
}