package com.outline.mixin.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.outline.client.render.common.OutlineSubmitDispatcher;
import com.outline.client.render.common.rule.OutlineStyle;
import com.outline.client.render.common.state.CurrentItemContext;
import java.util.List;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({SubmitNodeCollection.class})
public abstract class SubmitNodeCollectionMixin {
   /**
    * 对齐参考模组 custom-glow-enchantment-outline 的核心发光手法：只要该物品会被描边，就把 {@code submitItem}
    * 的光照参数 {@code packedLight} 强制成全亮，使本体（及原版本体流光）在光影下整体被 bloom 成发光，而不只是靠一圈细环。
    * 仅针对手持与展示框/掉落等世界物品；GUI 图标不受影响（保持普通光照，避免背包图标被提亮）。
    *
    * <p>规则本身只有一份：{@link OutlineStyle#boostedPackedLight}，盾牌/三叉戟这类不走 {@code submitItem} 的特殊模型
    * 读的是同一句，两边不会再改一漏一。
    */
   @ModifyVariable(
      method = {"submitItem"},
      at = @At("HEAD"),
      ordinal = 0,
      argsOnly = true
   )
   private int enchantment_outline$fullbrightItem(int packedLight) {
      return OutlineStyle.boostedPackedLight(packedLight, CurrentItemContext.stack(), CurrentItemContext.context());
   }

   /**
    * 统一物品描边的唯一钩子：薄桥接。只把原版调用参数递给渲染层的提交入口
    * {@link OutlineSubmitDispatcher#onItemSubmit}，「该不该描、多粗、走哪条通道」全部在那一处决定；
    * 开关光影共用同一份线条几何与同一条 hull 管线，只有重放时机与相机来源不同 → 观感一致。
    */
   @Inject(
      method = {"submitItem"},
      at = {@At("HEAD")},
      cancellable = true
   )
   private void enchantment_outline$outline(PoseStack poseStack, ItemDisplayContext displayContext, int packedLight, int packedOverlay, int outlineColor, int[] tintLayers, List<BakedQuad> quads, ItemStackRenderState.FoilType foilType, CallbackInfo ci) {
      ItemStack stack = CurrentItemContext.stack();
      Object self = this;
      OutlineSubmitDispatcher.onItemSubmit(
         self instanceof OrderedSubmitNodeCollector collector ? collector : null, poseStack, stack, packedLight, packedOverlay, tintLayers, quads, foilType
      );
   }
}