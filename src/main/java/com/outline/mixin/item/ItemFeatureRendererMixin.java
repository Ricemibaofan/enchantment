package com.outline.mixin.item;

import com.outline.client.config.OutlineConfig;
import com.outline.client.render.submit.armor.ArmorBodyGlint;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ItemFeatureRenderer.class})
public abstract class ItemFeatureRendererMixin {
   /**
    * 控制物品本体的原版附魔流光。模型姿态被登记为盔甲件（见 {@link ArmorBodyGlint}）的提交走盔甲开关，
    * 其余（工具、武器等）走工具/武器开关；两者关闭时取消提交，只留本模组的彩色描边。本模组自己的描边环及其
    * 微光由 {@link com.outline.client.render.common.rule.OutlineStyle#glintEnabledFor} 按物品类别单独门控。
    */
   @Inject(
      method = {"prepareFoilSubmit"},
      at = {@At("HEAD")},
      cancellable = true
   )
   private void enchantment_outline$hideBodyGlint(ItemFeatureRenderer.Submit submit, CallbackInfo ci) {
      OutlineConfig config = OutlineConfig.INSTANCE;
      boolean armor = submit != null && ArmorBodyGlint.isArmor(submit.pose().pose());
      boolean enabled = armor ? config.armorGlint : config.toolGlint;
      if (!enabled) {
         ci.cancel();
      }
   }
}
