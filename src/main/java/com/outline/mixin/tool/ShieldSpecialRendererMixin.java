package com.outline.mixin.tool;

import com.mojang.blaze3d.vertex.PoseStack;
import com.outline.client.config.OutlineConfig;
import com.outline.client.render.common.pipeline.ArmorGlintRenderTypes;
import com.outline.client.render.common.rule.OutlineStyle;
import com.outline.client.render.common.stage.IrisCompat;
import com.outline.client.render.common.state.CurrentItemContext;
import com.outline.client.render.submit.item.DisplayItemOutlineRenderer;
import com.outline.client.render.submit.item.HeldItemOutlineRenderer;
import com.outline.client.render.submit.item.SpecialModelOutlineRenderer;
import net.minecraft.client.model.object.equipment.ShieldModel;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState.FoilType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.special.ShieldSpecialRenderer;
import net.minecraft.client.resources.model.sprite.SpriteGetter;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Unit;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ShieldSpecialRenderer.class})
public abstract class ShieldSpecialRendererMixin {
   /**
    * 盾牌无花纹基底贴图的<b>原始文件 id</b>：{@code ArmorTextureAlpha} 按资源路径直接读它的 alpha,得到的就是盾牌外形剪影
    * （圆角盾板的轮廓）。盾牌本体虽由图集精灵 {@code Sheets.SHIELD_BASE} 绘制,但 ShieldModel 的各面 UV 归一化铺满这张
    * 64×64 底图,故把这张底图交给盔甲那套 {@code ArmorModelThickener},追出的剪影与本体逐像素对应。
    */
   private static final Identifier SHIELD_BASE_TEXTURE = Identifier.fromNamespaceAndPath("minecraft", "textures/entity/shield/shield_base_nopattern.png");

   @Shadow
   @Final
   private ShieldModel model;

   @Shadow
   @Final
   private SpriteGetter sprites;

   /**
    * 原版附魔开关门控：开时把 glint 形参原样传下去，让原版本体自己画 entityGlint 微光（与本模组描边环共存）；
    * 关时强制 false，只留彩色描边。
    */
   @ModifyVariable(
      method = {"submit"},
      at = @At("HEAD"),
      ordinal = 0,
      argsOnly = true
   )
   private boolean enchantment_outline$noBodyGlint(boolean glint) {
      return OutlineConfig.INSTANCE.toolGlint ? glint : false;
   }

   /**
    * 盾牌本体的亮度门控：与三叉戟/普通物品同一条满亮规则，使展示框里不再偏暗。ordinal=0 对应 submit 的首个 int 形参 packedLight。
    */
   @ModifyVariable(
      method = {"submit"},
      at = @At("HEAD"),
      ordinal = 0,
      argsOnly = true
   )
   private int enchantment_outline$fullbrightSpecial(int packedLight) {
      return OutlineStyle.boostedPackedLight(packedLight, CurrentItemContext.stack(), CurrentItemContext.context());
   }

   /**
    * 盾牌的描边：走<b>盔甲那套晚窗口轮廓机制</b>（{@link SpecialModelOutlineRenderer}），但<b>按是否带装饰分叉</b>：
    * <ul>
    *   <li><b>纯色盾</b>（无 banner 花纹、无基底色）：能忠实重绘盾板抠内部 → 走晚窗口（壳(晚)→盾板重绘抠内部→流光），第三人称重叠处不消失且干净。</li>
    *   <li><b>装饰盾</b>（有花纹/染色）：徽记由 {@code BannerRenderer#submitPatterns} 固定画在 order≈0、无法搬进晚窗口（晚重绘会把徽记整片盖掉），
    *       故保守走靠前壳（交原版本体后画抠内部），保证不丢徽记。</li>
    * </ul>
    */
   @Inject(
      method = {"submit"},
      at = {@At("HEAD")}
   )
   private void enchantment_outline$specialOutline(DataComponentMap components, PoseStack poseStack, SubmitNodeCollector collector, int packedLight, int packedOverlay, boolean glint, int outlineColor, CallbackInfo ci) {
      ItemStack stack = CurrentItemContext.stack();
      ItemDisplayContext context = CurrentItemContext.context();
      if (HeldItemOutlineRenderer.shouldOutline(stack, context) || DisplayItemOutlineRenderer.shouldOutline(stack, context, FoilType.NONE)) {
         // 与原版 body 绘制同亮度（满亮门控后），使晚窗口重绘的盾板与原版逐像素一致。
         int light = OutlineStyle.boostedPackedLight(packedLight, stack, context);
         // 复刻原版 spriteId 判定：有花纹或基底色 = 装饰盾。
         BannerPatternLayers patterns = components != null
             ? components.getOrDefault(DataComponents.BANNER_PATTERNS, BannerPatternLayers.EMPTY)
             : BannerPatternLayers.EMPTY;
         DyeColor baseColor = components != null ? components.get(DataComponents.BASE_COLOR) : null;
         boolean decorated = !patterns.layers().isEmpty() || baseColor != null;
         // 纯色盾：忠实重绘无花纹盾板抠内部（+ 流光）；装饰盾： repaint 交空，壳退回靠前、由原版本体抠内部。
         // 握把（handle）套在手上：关光影时这一圈 rim 压在手臂/手部上观感差，单独跳过不出壳几何
         // （用户 2026-11-06 要求）；开光影维持现状（那一圈在光影合成里本就服帖）。
         SpecialModelOutlineRenderer.BodyRepaint repaint = decorated ? null : (c, posed, base) -> {
            c.order(SpecialModelOutlineRenderer.bodySlot(base)).submitModel(this.model, Unit.INSTANCE, posed, light, packedOverlay, -1, Sheets.SHIELD_BASE_NO_PATTERN, this.sprites, outlineColor, null);
            if (OutlineConfig.INSTANCE.toolGlint) {
               // 补画流光按光影状态二选一（同盔甲 submitArmorGlintOverBody 的配方，2026-11-06）：开光影走原版
               // entityGlint（光影包认得、深度链里接缝本就对得上）；关光影走自绘遮罩管线——原版 EQUAL 判据在
               // 壳/本体/补画分 program 的接缝处逐位对不上 → 流光片状、断在两面交接处；遮罩绑盾牌无花纹底图
               // （与本体/剪影同一张、同 UV、同阈值），深度放宽为 LESS_OR_EQUAL+恒前推。
               c.order(base + 2).submitModel(this.model, Unit.INSTANCE, posed,
                   IrisCompat.isShaderPackInUse() ? RenderTypes.entityGlint()
                       : ArmorGlintRenderTypes.armorEntityGlint(SHIELD_BASE_TEXTURE),
                   light, packedOverlay, -1, this.sprites.get(Sheets.SHIELD_BASE_NO_PATTERN), 0, null);
            }
         };
         SpecialModelOutlineRenderer.submitOutline(collector, poseStack, stack, this.model, SHIELD_BASE_TEXTURE, repaint,
             IrisCompat.isShaderPackInUse() ? name -> false : name -> name.equals("handle"));
      }
   }
}