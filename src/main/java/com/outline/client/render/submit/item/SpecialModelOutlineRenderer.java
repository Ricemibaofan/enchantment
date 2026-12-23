package com.outline.client.render.submit.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.outline.client.geometry.armor.ArmorModelThickener;
import com.outline.client.geometry.armor.ArmorModelThickener.Silhouette;
import com.outline.client.geometry.common.OutlineGeometry;
import com.outline.client.render.common.pipeline.ArmorOutlineRenderTypes;
import com.outline.client.render.common.color.OutlineColor;
import com.outline.client.render.common.color.OutlineColor.Feature;
import com.outline.client.render.common.rule.OutlineStyle;
import com.outline.client.render.common.state.DisplayScale;
import com.outline.client.render.common.stage.IrisCompat;
import java.util.function.Predicate;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * 立体特殊模型物品（三叉戟 / 盾牌）的描边：直接复用<b>盔甲那套轮廓渲染机制</b>——它本就是给「实体模型 + 实体贴图」设计的。
 *
 * <p>做法与 {@code ArmorOutlineRenderer.submitArmorOutline} 同构。描边能否在第三人称与实体重叠处不消失，取决于<b>时序窗口</b>：
 * <ol>
 *   <li><b>晚窗口（{@link #submitOutline} 传入 {@code repaint} 时）</b>：颜色壳排在极晚的正 order（{@link #RIM_BASE_ORDER}，几乎所有世界几何与手臂之后），
 *       紧随一次<b>忠实复刻原版本体的不透明重绘</b>（{@code repaint}，晚+1）把落在本体像素上的壳内部抠掉、只剩最外圈贴体 rim；若带附魔微光，
 *       再补画一次 {@code entityGlint}（{@code repaint} 内部，晚+2）。因为壳/本体/流光整体排在最后，手臂（order≈0 先画完）盖不到 rim →
 *       第三人称重叠处不再消失，同时本体抠内部保证干净。这正是盔甲第三人称不消失的同一条配方。</li>
 *   <li><b>靠前壳（{@code repaint==null}）</b>：颜色壳以极靠前 order（{@link #EARLY_RIM_ORDER}）提交，交给原版本体（紧随、order≈0）抠掉内部。
 *       用于「本体重绘无法忠实复刻」的场景（带花纹盾牌——徽记由 {@code BannerRenderer#submitPatterns} 固定画在 order≈0，搬不进晚窗口，
 *       晚重绘盾板会把徽记整片盖掉），此时保持干净的靠前方案。</li>
 * </ol>
 *
 * <p><b>深度补层（{@link #DEPTH_MARK_ORDER}=9127912，排在所有内容之后，开光影跳过）</b>：颜色壳/重绘均不写深度，
 * 但色壳不写深度 ⇒ rim 那圈外溢像素在深度缓冲里是空的 → 其后画的半透明层/展示框会把环盖掉。
 * 用 {@link ArmorOutlineRenderTypes#armorOutlineDepth}（ENTITIES_CUTOUT 管线、不注册 Iris）在一切颜色与本体重绘之后
 * 写入「内缩」变体几何（recessDepth，z∈[-0.02,-0.01]）的深度——与盔甲同实现、同通道、同 order 规则。
 * 内缩几何在 reversed-z 下写入的值严格小于体表深度；ENTITIES_CUTOUT 通道内本体先画、补层后画，
 * GTOE + 已有体表深度自动拒之身体像素外（只写 rim，决不碰体表）→ 后续 ENTITIES_TRANSLUCENT
 * 半透明层的 LESS_OR_EQUAL 在 rim 像素上被挡——轮廓不消失。
 * 不注册 Iris 为本管线时、Iris 不替换它的片元着色器 → 原版 armor_outline.fsh 只写 gl_FragColor
 * （单 output），颜色掩码 0 真正阻断它，且不对 colortex1+ 做任何 MRT 写入 → Photon deferred
 * 的流光遮挡复核看到一致的 G-buffer 数据 → 流光不裂。
 *
 * <p>{@code ArmorModelThickener} 对三叉戟/盾走 {@code Silhouette.OUTER}（逐面追最外轮廓），逐 cube 面边界矩形中落在模型中间的面接缝全靠本体重绘抹掉——
 * 所以两条分支都必须有"本体在上抠环"这一步（晚窗口用 {@code repaint}，靠前交给原版本体）。
 *
 * <p>颜色与粗细用 {@link Feature#HELD}（与手持工具同一条），保证描边和普通工具一样粗、同色系。
 */
public final class SpecialModelOutlineRenderer {
   /**
    * 晚窗口基址：几乎整帧最后，手臂/身体（order≈0）盖不到壳（与盔甲 {@code LATE_RIM_ORDER} 同理）。仅在提供 {@code repaint} 时使用。
    * <p>为什么不能直接用盔甲的 9124657：盔甲窗口按到相机距离往上加档（LATE_RIM_ORDER+(250-idx)*5+槽位，最高到
    * 9124657+1250+3=9125910），玩家自己穿的附魔甲几乎总是近距高桶——若三叉戟/盾牌壳固定在 9124657，盔甲的<b>不透明
    * 本体重绘</b>永远排在壳之后，重叠处把三叉戟/盾牌的描边环盖掉（描边壳不写深度，挡不住重绘）。故本基址静态提到
    * 所有盔甲窗口之上（+1255，含一档窗口间隙）：谁遮谁改由<b>深度测试</b>判定——壳与本体重绘都做 GREATER_THAN_OR_EQUAL
    * 测深，三叉戟真在盔甲后面时壳/重绘/流光都会被深度剔除，在前时描边不再消失。
    */
   private static final int RIM_BASE_ORDER = 9125912;
   /** 靠前壳 order：远低于原版本体（order≈0），靠本体后画抠掉内部（与盔甲 {@code EARLY_RIM_ORDER} 同理）。无 {@code repaint} 时使用。 */
   private static final int EARLY_RIM_ORDER = -9124657;
   /** 本体重绘相对晚窗口基址的偏移档（紧随壳、抠掉内部脏线）。 */
   private static final int RIM_BODY_SLOT = 1;
   /**
    * 深度补层必须排在<b>所有</b>颜色绘制与本体重绘之后，而不是赶在描边前面。试过把预留提到描边之前：
    * 整片填实当场回来——只要壳写过的深度先于本体重画，重画就在壳与本体重叠的像素上输给预留层，抠环失效。
    * 与盔甲 {@link ArmorOutlineRenderer#LATE_RIM_DEPTH_ORDER}（LATE_RIM_ORDER + 2000）同理。
    */
   private static final int DEPTH_MARK_ORDER = 9127912;

   private SpecialModelOutlineRenderer() {
   }

   /** 晚窗口本体重绘回调：由调用方（各特殊模型 mixin）忠实复刻原版本体的那次提交，排在壳之后一档以抠掉描边内部。 */
   @FunctionalInterface
   public interface BodyRepaint {
      /**
       * @param collector 提交收集器
       * @param posed     与描边壳逐像素对齐的位姿（渲染器内部构造的拷贝）
       * @param baseOrder 晚窗口基址（{@link #RIM_BASE_ORDER}）；本体应画在 {@code baseOrder + }{@link #RIM_BODY_SLOT}，流光再靠后一档
       */
      void repaint(SubmitNodeCollector collector, PoseStack posed, int baseOrder);
   }

   /**
    * 提交一份「立体特殊模型」的描边壳。
    *
    * @param texture 该实体模型的贴图 id（如 {@code TridentModel.TEXTURE}）；壳的剪影从它的 alpha 追出。为空则无法追剪影，直接跳过。
    * @param repaint 晚窗口本体重绘回调；非空 → 走“壳(晚)→本体抠内部(晚)→深度补层”，第三人称重叠不消失且干净；为空 → 走“壳(靠前)→原版本体抠内部”的保守路径。
    */
   public static void submitOutline(SubmitNodeCollector collector, PoseStack poseStack, ItemStack stack, Model<?> model,
                                    @Nullable Identifier texture, @Nullable BodyRepaint repaint) {
      submitOutline(collector, poseStack, stack, model, texture, repaint, name -> false);
   }

   /**
    * 同上，额外接受“跳过描边几何的零件”判据（按模型零件名）：被跳过的零件不出壳几何、也不进深度补层，
    * 本体重绘与流光补画不受影响（那是调用方 repaint 里的事）。
    * 例：盾牌关光影时握把（handle）套在手上、那一圈 rim 观感差，由调用方传判据单独去掉它。
    */
   public static void submitOutline(SubmitNodeCollector collector, PoseStack poseStack, ItemStack stack, Model<?> model,
                                    @Nullable Identifier texture, @Nullable BodyRepaint repaint, Predicate<String> skipPartNames) {
      if (collector == null || texture == null || IrisCompat.isShadowPass()) {
         return;
      }
      float offset = OutlineColor.thicknessPixels(Feature.HELD, stack) * DisplayScale.factor();
      int color = OutlineColor.colorAt(Feature.HELD, stack);
      RenderType shellType = ArmorOutlineRenderTypes.armorOutline(OutlineGeometry.WHITE_TEXTURE);
      PoseStack posed = new PoseStack();
      posed.last().pose().set(poseStack.last().pose());
      posed.last().normal().set(poseStack.last().normal());
      // OUTER：只追最外轮廓（三叉戟齿缝这类与外部连通的空腔不会被填成实心 blob，也不会描出内部碎线）。
      Model<Object> shell = ArmorModelThickener.thicken(model, id -> shellType, offset, texture, posed.last().pose(), Silhouette.OUTER, skipPartNames, false);
      // 深度补层专用的「内缩」变体（GeomKey 含 recessDepth，与色壳各自缓存）：XY 足迹逐像素相同，但薄条整体退到
      // 本体表面平面之后（z∈[-0.02,-0.01]）——本体像素上补层必输于已有本体深度、被深度测试剪剔，不会被 photon
      // 的流光遮挡复核误判成遮光物（贴平 z=0 曾因合成顶点 1-ulp 舍入差在近处被判更近→片状丢流光）。
      // 内缩几何是本方案的核心：它在 reversed-z 下写入的深度值严格<b>小于</b>体表深度，因而 ENTITIES_TRANSLUCENT
      // 半透明层（LESS_OR_EQUAL，深度与体表同级）在 rim 像素上被判为"比内缩更近但被 LESS_OR_EQUAL 拒绝"→
      // 玩家皮肤半透明层被隔挡、轮廓不消失；而 ENTITIES_CUTOUT 实体写入时内缩深度已因 GTOE 被体表深度
      // 替除→流光 EQUAL 判据读到的始终是体表深度、不接触内缩值→流光不裂。
      Model<Object> depthShell = ArmorModelThickener.thicken(model, id -> shellType, offset, texture, posed.last().pose(), Silhouette.OUTER, skipPartNames, true);
      // 有回调 = 晚窗口（紧随本体重绘抠内部，第三人称不被手臂遮挡）；无回调 = 靠前壳（交给原版本体后画抠内部）。
      int shellOrder = repaint != null ? RIM_BASE_ORDER : EARLY_RIM_ORDER;
      collector.order(shellOrder).submitModel(shell, null, posed, shellType, OutlineStyle.FULLBRIGHT_LIGHT, OverlayTexture.NO_OVERLAY, color, null, 0, null);
      if (repaint != null) {
         repaint.repaint(collector, posed, RIM_BASE_ORDER);
      }
      if (IrisCompat.isShaderPackInUse()) {
         return;
      }
      RenderType depthType = ArmorOutlineRenderTypes.armorOutlineDepth(OutlineGeometry.WHITE_TEXTURE);
      collector.order(DEPTH_MARK_ORDER).submitModel(depthShell, null, posed, depthType, OutlineStyle.FULLBRIGHT_LIGHT, OverlayTexture.NO_OVERLAY, color, null, 0, null);
   }

   /** 供 {@link BodyRepaint} 实现引用：本体重绘应落到的晚窗口档位（{@link #RIM_BASE_ORDER}+1）。 */
   public static int bodySlot(int baseOrder) {
      return baseOrder + RIM_BODY_SLOT;
   }
}