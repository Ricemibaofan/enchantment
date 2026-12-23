package com.outline.mixin.armor;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.outline.client.config.OutlineConfig;
import com.outline.client.render.submit.armor.ArmorOutlineRenderer;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin({EquipmentLayerRenderer.class})
public abstract class EquipmentLayerRendererMixin {
   @WrapOperation(
      method = {"renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V"},
      at = {@At(
   value = "INVOKE",
   target = "Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/TextureAtlasSprite;ILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V",
   ordinal = 0
)}
   )
   private <S> void enchantment_outline$armorOutline(OrderedSubmitNodeCollector instance, Model<? super S> model, S state, PoseStack poseStack, RenderType renderType, int light, int overlay, int tintColor, @Nullable TextureAtlasSprite sprite, int outlineColor, ModelFeatureRenderer.@Nullable CrumblingOverlay crumblingOverlay, Operation<Void> original, @Local(argsOnly = true) SubmitNodeCollector submitNodeCollector, @Local(argsOnly = true) ItemStack itemStack, @Local(name = "layerTexture") Identifier layerTexture) {
      ArmorOutlineRenderer.submitArmorOutline(submitNodeCollector, poseStack, itemStack, model, state, layerTexture, renderType, light, overlay, tintColor, sprite, outlineColor, crumblingOverlay);
      original.call(instance, model, state, poseStack, renderType, light, overlay, tintColor, sprite, outlineColor, crumblingOverlay);
   }

   /**
    * {@code renderLayers} 里第二个 {@code submitModel} 调用画的是穿戴盔甲的附魔流光
    * （{@code RenderTypes.armorEntityGlint()}）。受盔甲“原版附魔”开关控制：开启时照常提交，关闭时丢弃该调用，
    * 只留本模组的彩色描边。描边的本体重画会盖掉原版那笔，故紧接重画之后再补画一层<b>自绘遮罩版</b>流光
    * （{@code ArmorGlintRenderTypes}：原版 EQUAL 遮罩在补画路线的接缝处成片失效，见其类注释）。
    */
   @WrapOperation(
      method = {"renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V"},
      at = {@At(
   value = "INVOKE",
   target = "Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/TextureAtlasSprite;ILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V",
   ordinal = 1
)}
   )
   private <S> void enchantment_outline$armorGlint(OrderedSubmitNodeCollector instance, Model<? super S> model, S state, PoseStack poseStack, RenderType renderType, int light, int overlay, int tintColor, @Nullable TextureAtlasSprite sprite, int outlineColor, ModelFeatureRenderer.@Nullable CrumblingOverlay crumblingOverlay, Operation<Void> original, @Local(argsOnly = true) SubmitNodeCollector submitNodeCollector, @Local(argsOnly = true) ItemStack itemStack, @Local(name = "layerTexture") Identifier layerTexture) {
      if (OutlineConfig.INSTANCE.armorGlint) {
         original.call(instance, model, state, poseStack, renderType, light, overlay, tintColor, sprite, outlineColor, crumblingOverlay);
         // 描边会晚于本层重画不透明本体而埋掉原版流光；紧接本体重画之后把流光补回盔甲上（换自绘遮罩管线，见 ArmorOutlineRenderer）。
         ArmorOutlineRenderer.submitArmorGlintOverBody(submitNodeCollector, poseStack, itemStack, model, state, layerTexture, light, overlay, sprite, outlineColor, crumblingOverlay);
      }
   }

   /**
    * {@code renderLayers} 里第三个 {@code submitModel} 调用画锻造纹饰层（{@code Sheets.armorTrimsSheet}）。描边会在很晚的 order
    * 不透明重绘画本体，把纹饰埋掉；这里在重画之后把同一份纹饰重新提交进描边窗口，保住锻造/附魔套装的纹饰。
    * 非盔甲/不描边的堆叠在辅助方法内部过滤。
    */
   @WrapOperation(
      method = {"renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V"},
      at = {@At(
   value = "INVOKE",
   target = "Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/TextureAtlasSprite;ILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V",
   ordinal = 2
)}
   )
   private <S> void enchantment_outline$armorTrimRedraw(OrderedSubmitNodeCollector instance, Model<? super S> model, S state, PoseStack poseStack, RenderType renderType, int light, int overlay, int tintColor, @Nullable TextureAtlasSprite sprite, int outlineColor, ModelFeatureRenderer.@Nullable CrumblingOverlay crumblingOverlay, Operation<Void> original, @Local(argsOnly = true) SubmitNodeCollector submitNodeCollector, @Local(argsOnly = true) ItemStack itemStack) {
      original.call(instance, model, state, poseStack, renderType, light, overlay, tintColor, sprite, outlineColor, crumblingOverlay);
      ArmorOutlineRenderer.submitArmorTrimOverBody(submitNodeCollector, poseStack, itemStack, model, state, renderType, light, overlay, tintColor, sprite, outlineColor, crumblingOverlay);
   }
}
