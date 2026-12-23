package com.outline.mixin.world;

import com.outline.client.render.common.stage.OutlineChainTail;
import com.outline.client.render.OutlineDeferred;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 世界描边重放的三个触发点。字节码实锤 vanilla LevelRenderer.render 顺序：
 * execute → popMatrix → PreparedFrame.close；而 Iris 把 iris$endLevelRender（手部通道 + 整条后链合成
 * finalizeLevelRendering）注入在 popMatrix <b>之前</b>。于是：
 * <ul>
 *   <li><b>execute 之后</b>：关光影直接重放世界物品（无 Iris 干扰）；开光影只能在这里重放<b>自己第三人称
 *   手持</b>那一件 —— 后链还没跑、绑着的仍是光影包那张 G-buffer，环才能吃 bloom。model-view 也仍是相机变换，
 *   先把这一份存下来供链尾恢复。</li>
 *   <li><b>popMatrix 之后</b>：开光影剩下的世界物品（展示框 / 掉落 / 别人手持）只能挂这里 —— 到了后链之后，
 *   挂 execute 之后画的原始色会被 finalizeLevelRendering 整幅洗掉（第三人称轮廓消失的老因）。</li>
 * </ul>
 */
@Mixin(
   value = {LevelRenderer.class},
   priority = 500
)
public abstract class LevelRendererMixin {
   /** 关光影世界物品 + 开光影链前（自己第二 / 三人称手持）两个锚点：主帧图执行完（天气 / 粒子之后）。 */
   @Inject(
      method = {"render"},
      at = {@At(
         value = "INVOKE",
         target = "Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;execute(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder$Inspector;)V",
         shift = At.Shift.AFTER
      )}
   )
   private void enchantment_outline$replayAfterWorld(CallbackInfo ci) {
      // execute 之后、popMatrix 之前：model-view 仍是相机变换的干净点，先存一份供开光影链尾重放恢复。
      OutlineChainTail.captureModelView();
      OutlineDeferred.onAfterWeatherNoShader();
      // 同一个锚点再走开光影的链前那一句：Iris 的后链尚未开始，这里的像素直接进 G-buffer。
      OutlineDeferred.onBeforeChainWithShader();
   }

   /** 开光影锚点：Iris 的 finalizeLevelRendering 注入在 popMatrix 之前（链尾回拷也在它里面），popMatrix 之后才是唯一安全的链尾。 */
   @Inject(
      method = {"render"},
      at = {@At(
         value = "INVOKE",
         target = "Lorg/joml/Matrix4fStack;popMatrix()Lorg/joml/Matrix4fStack;",
         shift = At.Shift.AFTER
      )}
   )
   private void enchantment_outline$replayAfterIrisChain(CallbackInfo ci) {
      OutlineDeferred.onAfterWeatherWithShader();
   }
}
