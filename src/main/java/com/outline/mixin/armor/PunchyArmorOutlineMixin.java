package com.outline.mixin.armor;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.outline.client.render.submit.armor.ArmorOutlineRenderer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;


@Mixin(targets = "punchy.client.render.PunchyArmRenderer")
public class PunchyArmorOutlineMixin {
   /** 仅在 Punchy 渲染第一人称手臂袖子时为真，使共享的盔甲辅助方法只描这一段。 */
   private static boolean renderingArmSleeve;

   @Inject(method = "renderArmArmor", at = @At("HEAD"))
   private static void enchantment_outline$beginArmSleeve(CallbackInfo ci) {
      renderingArmSleeve = true;
   }

   @Inject(method = "renderArmArmor", at = @At("RETURN"))
   private static void enchantment_outline$endArmSleeve(CallbackInfo ci) {
      renderingArmSleeve = false;
   }

   @WrapOperation(
      method = {"renderArmorLayersOnPart"},
      at = {@At(
   value = "INVOKE",
   target = "Lnet/minecraft/client/renderer/rendertype/RenderTypes;armorCutoutNoCull(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/rendertype/RenderType;"
)}
   )
   private static RenderType enchantment_outline$punchyFirstPersonArmor(Identifier texture, Operation<RenderType> original,
      @Local(argsOnly = true) ModelPart part,
      @Local(argsOnly = true) ItemStack itemStack,
      @Local(argsOnly = true) PoseStack poseStack,
      @Local(argsOnly = true) SubmitNodeCollector collector) {
      RenderType result = original.call(texture);
      if (renderingArmSleeve) {
         ArmorOutlineRenderer.submitFirstPersonArmorOutline(collector, poseStack, itemStack, part, texture);
      }
      return result;
   }
}
