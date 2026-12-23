package com.outline.mixin.item;

import com.outline.client.render.submit.armor.ArmorBodyGlint;
import com.outline.client.render.OutlineDeferred;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({FeatureRenderDispatcher.class})
public abstract class FeatureRenderDispatcherMixin {
   @Inject(
      method = {"renderAllFeatures"},
      at = {@At("RETURN")}
   )
   private void enchantment_outline$afterFeatureFlush(SubmitNodeStorage submitNodeStorage, CallbackInfo ci) {
      // 本帧所有 feature flush 完，在<b>采集这些条目的那次手部绘制自己的通道内</b>当场收尾（开光影：Iris 会用自己的
      // FeatureRenderDispatcher 实例跑手部，本注入天然落在那个通道里，本体深度与 live 矩阵都还在场）。
      OutlineDeferred.finishHandAfterItem();
      // 世界物品（展示框/掉落/第三人称手持）不在此排空：中段太早会被展示框实体背板盖住，
      // 改由 LevelRendererMixin 在帧末（framegraph execute 之后）统一重放。
      // 本帧的盔甲姿态已被原版 foil flush 消费完；丢弃以免集合无限增长、或让后续帧继承陈旧姿态。
      ArmorBodyGlint.clear();
   }
}
