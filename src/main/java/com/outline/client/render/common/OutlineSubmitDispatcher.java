package com.outline.client.render.common;

import com.outline.client.render.OutlineDeferred;

import com.mojang.blaze3d.vertex.PoseStack;
import com.outline.client.geometry.common.OutlineGeometry;
import com.outline.client.geometry.common.OutlineHull;
import com.outline.client.geometry.common.OutlineHullBuilder;
import com.outline.client.render.common.color.OutlineColor;
import com.outline.client.render.common.color.OutlineColor.Feature;
import com.outline.client.render.submit.gui.GuiOutlineRenderer;
import com.outline.client.render.submit.item.DisplayItemOutlineRenderer;
import com.outline.client.render.submit.item.HeldItemOutlineRenderer;
import com.outline.client.render.common.pipeline.OutlineHullRenderTypes;
import com.outline.client.render.common.rule.OutlineStyle;
import com.outline.client.render.common.state.CurrentItemContext;
import com.outline.client.render.common.state.DisplayScale;
import com.outline.client.render.submit.armor.ArmorBodyGlint;
import com.outline.client.render.common.stage.IrisCompat;
import java.util.List;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState.FoilType;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 渲染轮廓层的提交入口：一次 {@code submitItem} 该不该描边、描多粗、走哪条通道，全部在这里判定。
 *
 * <p>mixin 只负责把原版调用参数递进来（薄桥接），本类是唯一的规则落点：所有物品（含盾牌 / 三叉戟）一律经
 * {@link #onItemSubmit} 走通用烘焙 quad 通道，不再有第二条描边实现。
 *
 * <p>三类落点：
 * <ul>
 *   <li><b>GUI</b>：界面通道，把图标同批提交（环跟着本体的批次一起落）；</li>
 *   <li><b>第一人称手持</b>（{@code handPhase}）：进手部表，在采集它的那次手部绘制同一通道内当场重放；</li>
 *   <li><b>第二、三人称 + 世界</b>（第三人称手持 / 展示框 / 掉落）：进世界表，开关光影<b>共用</b>这一条，
 *       不取消原版提交，环与本体一起在链尾重放。</li>
 * </ul>
 * 世界落点用的 {@code hull} 管线未注册给 Iris ⇒ 不被打光、不进 TAA、不进 bloom，逐顶点色即最终色 →
 * 开关光影观感一致；第一人称落点那么环走 {@code shaderHand()}（进 G-buffer，靠光影包材质号 200 协议保护）。
 */
public final class OutlineSubmitDispatcher {
   private OutlineSubmitDispatcher() {
   }

   public static void onItemSubmit(
      @Nullable OrderedSubmitNodeCollector collector, PoseStack poseStack, ItemStack stack, int packedLight, int packedOverlay,
      int[] tintLayers, List<BakedQuad> quads, FoilType foilType
   ) {
      ItemDisplayContext context = CurrentItemContext.context();
      // 阴影通道不收集：Sodium 下主渲染不走 ChunkSectionsToRender.renderGroup，若在阴影期 capture，
      // 会被阴影期的重放提前画进阴影图并清空（或被 keepLatest 重复追加），导致屏幕上世界描边消失。
      if (stack.isEmpty() || quads.isEmpty() || IrisCompat.isShadowPass()) {
         return;
      }

      // 盔甲件登记模型姿态，供原版本体流光开关门控（ItemFeatureRenderer.prepareFoilSubmit）判盔甲/工具分流。
      if (OutlineStyle.isArmorItem(stack)) {
         ArmorBodyGlint.register(poseStack.last().pose());
      }

      Feature feature;
      float thickness;
      // 厚度 = 配置滑杆值 × 该展示上下文的缩放补偿：物品模型在手里/展示框里会被 ItemTransform 缩放，直接按模型空间
      // 画环会让缩放大的场景描边偏粗、缩放小的偏细。DisplayScale 记录正在应用的 ItemTransform.scale，按“参考缩放/实际
      // 缩放”把粗细拉回一致（钳制 0.25~4）；第一人称与第三人称共用同一参考值 → 两视角屏幕厚度一致。
      // GUI 走固定补偿，不受该系数影响。
      if (GuiOutlineRenderer.shouldOutlineGui(stack, context, foilType)) {
         feature = Feature.GUI;
         thickness = OutlineColor.thicknessPixels(Feature.GUI, stack);
      } else if (DisplayItemOutlineRenderer.shouldOutline(stack, context, foilType)) {
         feature = Feature.HELD;
         thickness = OutlineColor.thicknessPixels(Feature.HELD, stack) * DisplayScale.factor();
      } else if (HeldItemOutlineRenderer.shouldOutline(stack, context)) {
         feature = Feature.HELD;
         thickness = OutlineColor.thicknessPixels(Feature.HELD, stack) * DisplayScale.factor();
      } else {
         return;
      }

      // 线条几何由几何层产出（平面 2D 物品 / 立体与材质包 3D 物品两条支路在几何层内部分发）。
      List<OutlineHull> hulls = OutlineHullBuilder.buildFromQuads(quads, thickness);
      if (hulls.isEmpty()) {
         return;
      }
      route(collector, poseStack, stack, feature, hulls, quads, tintLayers, packedLight, packedOverlay, foilType);
   }

   /**
    * 投掷出去的三叉戟入口：几何同样从模型的真实立方体面抽，但它由 {@code ThrownTridentRenderer} 在<b>实体渲染
    * 通道</b>里提交 —— 那一份提交期上下文（{@link CurrentItemContext} 的展示上下文与手部阶段、
    * {@link com.outline.client.render.common.state.HeldEntityContext} 的持有者）全是上一次物品提交留下的残值，
    * 所以这里<b>不</b>过 {@link #route}（它靠 {@code handPhase()} 选落点），直接进世界表，并把画家排序要用的
    * 世界坐标当场传下去。准入判定已在提交钩子那侧按普通物品的同一条规则做完（{@code HeldItemOutlineRenderer}）。
    *
    * @param origin 该投掷物当下的世界坐标（只用于画家排序，不参与矩阵换算）
    */
   public static void onThrownSubmit(ItemStack stack, PoseStack poseStack, List<OutlineHull> hulls, @Nullable Vec3 origin, int packedLight, int packedOverlay) {
      if (stack.isEmpty() || hulls.isEmpty() || IrisCompat.isShadowPass()) {
         return;
      }
      OutlineDeferred.captureWorldAt(poseStack, stack, hulls, origin, packedLight, packedOverlay);
   }

   /**
    * 手持 / 展示框的立体特殊模型（三叉戟 / 盾牌）世界落点入口：与投掷三叉戟、与普通工具同一条<b>链尾重放</b>通道。
    *
    * <p>为什么走这里而不是盔甲壳那条实体通道：实体通道内的描边会被后画的玩家身体/手臂盖掉（第三人称“重叠部分消失”）；
    * 链尾重放在所有世界几何<b>之后</b>落像素，身体永远盖不到它——这正是普通工具第三人称不消失的原因。
    *
    * <p>本体交空表：特殊模型没有可重绘的烘焙 quad（与 {@link OutlineDeferred#captureWorldAt} 同理），重放时只落环。
    * 第一人称不走这里（受手部投影约束、由调用方分叉到盔甲壳那条）。
    */
   public static void onSpecialSubmit(PoseStack poseStack, ItemStack stack, List<OutlineHull> hulls, int packedLight, int packedOverlay) {
      if (stack.isEmpty() || hulls.isEmpty() || IrisCompat.isShadowPass()) {
         return;
      }
      OutlineDeferred.capture(poseStack, stack, hulls, List.of(), new int[0], packedLight, packedOverlay, FoilType.NONE);
   }

   /**
    * 唯一的三落点路由：GUI 内联 / 第一人称手表 / 世界表。两条入口共用，不再各自分叉。
    *
    * <p>GUI 落点要的是 {@link OrderedSubmitNodeCollector}，<b>不是</b> {@code SubmitNodeCollector}：图标所在的
    * {@code SubmitNodeCollection} 只实现了前者（后者是另一条接口，{@code SubmitNodeCollector} 反而继承自它）。
    * 按后者筛选会把 GUI 整条静默丢弃（实测快捷栏/物品栏只剩图标、没有描边）；反过来把它强转成收集器交给
    * 批量容器则每帧 CCE 崩。故此处只要求有序接口，拿不到时传 {@code null} 跳过——手部与世界两个落点仅进表，
    * 本来就不需要 collector。
    */
   private static void route(
      @Nullable OrderedSubmitNodeCollector collector, PoseStack poseStack, ItemStack stack, Feature feature, List<OutlineHull> hulls,
      List<BakedQuad> quads, int[] tintLayers, int packedLight, int packedOverlay, FoilType foilType
   ) {
      if (feature == Feature.GUI) {
         // GUI 环必须与图标同批内联提交，所以需要一个有序收集器；拿不到就跳过。
         if (collector != null) {
            OutlineGeometry.submitHulls(collector, poseStack, stack, feature, hulls, OutlineHullRenderTypes.hull());
         }
      } else if (CurrentItemContext.handPhase()) {
         // 第一人称手持：受手部投影约束，只能落在采集它的那次手部绘制同一通道内（当场 live 矩阵重放）。
         // 开光影时那份采集发生在 Iris 自己的手部通道里，环因此进到 G-buffer：本体深度在场（逐面环的背面
         // 条带自然被剔，线条粗细与关光影同语义），颜色与亮度由光影包侧的材质保留号 200 协议兜住
         // （d4 直通自发光、c1 禁止半透明层覆盖）。细节与实测均见 {@code WithShaderPass}。
         OutlineDeferred.captureHand(poseStack, stack, hulls, quads, tintLayers, packedLight, packedOverlay, foilType);
      } else {
         OutlineDeferred.capture(poseStack, stack, hulls, quads, tintLayers, packedLight, packedOverlay, foilType);
      }
   }
}