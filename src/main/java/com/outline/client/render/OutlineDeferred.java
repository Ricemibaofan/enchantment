package com.outline.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.outline.client.render.with_shader.WithShaderPass;
import com.outline.client.render.no_shader.NoShaderPass;
import com.outline.client.render.common.OutlineQueue;
import com.outline.client.geometry.common.OutlineHull;
import com.outline.client.render.common.stage.IrisCompat;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.item.ItemStackRenderState.FoilType;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 渲染轮廓层的对外入口（mixin 薄桥接只认这里）：把「谁在什么时候提交」翻译成「走哪条通道」。
 *
 * <p>分层职责（本模组的四条硬边界，任何光影兼容 bug 都能定位到其中一层）：
 * <ol>
 *   <li><b>配置层</b> {@code com.outline.client.config}：全部开关；</li>
 *   <li><b>轮廓几何描绘层</b> {@code com.outline.client.geometry}：只把模型/贴图变成线条几何（环带），
 *       内部分 armor / item（平面 2D 物品）/ pack3d（材质包把 2D 换成 3D 的兼容支路）/ model（从实体模型
 *       立方体面抽几何，供盾牌与三叉戟并进 pack3d 那一条逐面通道），
 *       <b>不读不写任何 GL 状态</b>；</li>
 *   <li><b>渲染轮廓层</b> {@code com.outline.client.render}：决定时机、相机与深度语义。
 *       通道按「光影开关 × 落点 × 门类」排成矩阵：{@code render.no_shader} 与 {@code render.with_shader} 带
 *       {@code first_person} / {@code held_in_world} / {@code third_person} 三个落点目录（关光影无链前 / 链尾之分，
 *       只有第一人称与第三人称两个），每个目录里再分 {@code Armor} / {@code Tool} /
 *       {@code Pack3d} 三格（分派表见 {@code render.common.CellMatrix}）；{@link OutlineQueue} 是两条通道共用的
 *       光影无关重放原子（收集、画家排序、环/本体/流光的落像素），{@code render.common} 还含管线；
 *       {@code render.submit} 是「谁该排队」的提交判据（armor / item / gui）；</li>
 *   <li><b>mixin 薄桥接</b> {@code com.outline.mixin}：只负责钩进原版时机，不放渲染逻辑。</li>
 * </ol>
 *
 * <p>关键原则：描边环绝不在 {@code submitItem} 里内联画，一律缓存后由通道在光影安全的时机重放
 * （详见 {@link OutlineQueue} 与两条通道类）。
 */
public final class OutlineDeferred {
   private OutlineDeferred() {
   }

   /** 世界物品（第二 / 三人称手持 / 展示框 / 掉落）：缓存进世界待重放表；自己手持那件走链前，其余走链尾。 */
   public static void capture(
      PoseStack poseStack, ItemStack stack, List<OutlineHull> outlineQuads, List<BakedQuad> itemQuads,
      int[] tintLayers, int light, int overlay, FoilType foilType
   ) {
      OutlineQueue.captureWorld(poseStack, stack, outlineQuads, itemQuads, tintLayers, light, overlay, foilType);
   }

   /** 第一人称手持：缓存进手部待重放表，同一手部通道内当场重放（不跨时机，故条目不存相机）。 */
   public static void captureHand(
      PoseStack poseStack, ItemStack stack, List<OutlineHull> outlineQuads, List<BakedQuad> itemQuads,
      int[] tintLayers, int light, int overlay, FoilType foilType
   ) {
      OutlineQueue.captureHand(poseStack, stack, outlineQuads, itemQuads, tintLayers, light, overlay, foilType);
   }

   /**
    * 实体渲染通道提交的世界物品（投掷出的三叉戟）：世界表，但画家排序原点由调用方当场给 ——
    * 那份提交期状态是上一次物品提交的残值，不能照读（细节见 {@link OutlineQueue#captureWorldAt}）。
    */
   public static void captureWorldAt(
      PoseStack poseStack, ItemStack stack, List<OutlineHull> outlineQuads, @Nullable Vec3 origin, int light, int overlay
   ) {
      OutlineQueue.captureWorldAt(poseStack, stack, outlineQuads, origin, light, overlay);
   }

   /**
    * 关光影：重放世界物品，挂在 {@code LevelRenderer.render} 主帧图 execute 之后（天气/粒子之后）。
    * 阴影通道跳过，避免把环画进阴影图并提前 clear。
    */
   public static void onAfterWeatherNoShader() {
      if (!IrisCompat.isShaderPackInUse() && !IrisCompat.isShadowPass()) {
         NoShaderPass.drawWorld();
      }
   }

   /**
    * 开光影 · <b>链前</b>：本地玩家自己第二 / 三人称手持的那件物品，挂在 {@code FrameGraphBuilder.execute}
    * 之后当场写进 G-buffer。为什么这一句就落在光影包的延迟链<b>之前</b>（而不是被后链盖掉），见
    * {@link WithShaderPass} 类注释；旧实现把它留在链尾，同一件物品的环在两个视角下就是两种观感。
    *
    * <p>与 {@link #onAfterWeatherNoShader()} 共用同一个锚点：那里 model-view 仍是相机变换、尚未被 popMatrix
    * 弹掉，所以这一路不需要任何矩阵快照。关光影下两张表在同一时机并成一份画家顺序重放，本方法直接空转。
    */
   public static void onBeforeChainWithShader() {
      if (IrisCompat.isShaderPackInUse() && !IrisCompat.isShadowPass()) {
         WithShaderPass.drawHeldInChain();
      }
   }

   /**
    * 开光影 · <b>链尾</b>：剩下的世界物品重放，挂在 {@code Matrix4fStack.popMatrix} 之后（= Iris 整条后链之后）。
    * 为什么不能与链前合并在同一个锚点、以及链尾为什么要恢复完整 FBO 与世界 model-view，见 {@link WithShaderPass}。
    */
   public static void onAfterWeatherWithShader() {
      if (IrisCompat.isShaderPackInUse() && !IrisCompat.isShadowPass()) {
         WithShaderPass.drawWorld();
      }
   }

   /** 手持：本帧所有 feature flush 完之后收尾——按光影开关分流到两条通道。 */
   public static void finishHandAfterItem() {
      // 第三人称必须整体跳过手部重放：Iris 的 HandRenderer.renderTranslucent 在 iris$endLevelRender 里
      // 无条件调用（canRender 只排除 detached/全景/睡觉/旁观，不查相机类型），其内部
      // iris$renderHandsWithCustomRenderer 会走我们的 submitHandsWithItems mixin → handPhase=true →
      // 第一人称变换的手部条目被 capture 进手部表。这些条目本应只进 Iris 手部延迟通道合成、
      // 第三人称下不回拷屏幕；若照常重放，第一人称手（含手持剑）就会以白色全不透明环＋真实光照暗本体
      // “悬空”出现在第三人称画面里（= 多出来的那把剑）。清空丢弃即可，第三人称手持由链前那一格负责。
      if (!Minecraft.getInstance().options.getCameraType().isFirstPerson()) {
         OutlineQueue.clearHand();
         return;
      }
      if (IrisCompat.isShaderPackInUse()) {
         WithShaderPass.finishHand();
      } else {
         NoShaderPass.finishHand();
      }
   }
}
