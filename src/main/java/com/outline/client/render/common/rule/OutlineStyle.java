package com.outline.client.render.common.rule;

import com.outline.client.config.OutlineConfig;
import com.outline.client.render.common.stage.IrisCompat;
import com.outline.client.render.submit.item.DisplayItemOutlineRenderer;
import com.outline.client.render.submit.item.HeldItemOutlineRenderer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.equipment.Equippable;

/** 共享门控：物品标识、白名单查询，以及“通用物品 / 手持上下文”判定。 */
public final class OutlineStyle {
   /** 全亮 packed light（block 240 / sky 240）。被描边/附魔物品本体与流光强制提亮到此档。 */
   public static final int FULLBRIGHT_LIGHT = 15728880;
   /**
    * {@code Item → 命名空间 id 串} 记忆表：白名单查询在<b>每次物品提交</b>里都要读 id，而 {@code getKey(...).toString()}
    * 每回都新建一个字符串，同一次提交常被连着要三四次（是否通用/是否白名单/单条目颜色）。注册表项与 id 的对应关系
    * 一生不变，故按 {@link Item} 对象缓存；资源重载时由 {@link #clearItemIdCache()} 丢掉旧注册表的实例。
    */
   private static final Map<Item, String> ITEM_IDS = new ConcurrentHashMap<>();

   private OutlineStyle() {
   }

   /** 资源重载钩子调用：注册表重建后旧 {@link Item} 实例已不再被引用，留着只是漏内存。 */
   public static void clearItemIdCache() {
      ITEM_IDS.clear();
   }

   public static boolean isHeldContext(ItemDisplayContext context) {
      return context.firstPerson() || context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND || context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
   }

   /** 是否为通用物品：白名单里标了无视附魔强制描边的条目（如不死图腾）。 */
   public static boolean isGeneral(ItemStack stack) {
      return OutlineConfig.INSTANCE.isGeneralItem(itemId(stack));
   }

   public static String itemId(ItemStack stack) {
      Item item = stack.getItem();
      return ITEM_IDS.computeIfAbsent(item, (value) -> BuiltInRegistries.ITEM.getKey(value).toString());
   }

   public static boolean whitelisted(ItemStack stack) {
      return OutlineConfig.INSTANCE.whitelistAllows(itemId(stack), EnchantmentHelper.hasAnyEnchantments(stack));
   }

   /** 是否带附魔流光（与 GUI 图标路径读的 {@code FoilType} 同一信号，含金苹果等常亮流光物品）。 */
   public static boolean glinted(ItemStack stack) {
      return stack.hasFoil();
   }

   /**
    * “带流光即描边”规则的准入判定：附魔书豁免。书的常驻流光让它永远“看起来像被附魔”，
    * 参考包也把附魔书做成独立可关选项（option-no-enchanted_book）；按用户要求直接不给它描边——
    * 四个通道（手持/展示/GUI 图标/特殊模型）都收敛到这一句，避免改一漏一。白名单仍不给它开后门
    * （默认不在名单里；若用户手动加入且免附魔，照常描边）。
    */
   public static boolean glintOutlinable(ItemStack stack) {
      return glinted(stack) && !stack.is(Items.ENCHANTED_BOOK);
   }

   /** 是否为可穿戴盔甲：{@code equippable} 组件占用盔甲槽（头/胸/腿/靴及其他盔甲类槽）。 */
   public static boolean isArmorItem(ItemStack stack) {
      Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
      return equippable != null && equippable.slot().isArmor();
   }

   /** 该物品受哪个原版流光开关控制：盔甲件一律走盔甲开关，其余走工具/武器开关。 */
   public static boolean glintEnabledFor(ItemStack stack) {
      OutlineConfig config = OutlineConfig.INSTANCE;
      return isArmorItem(stack) ? config.armorGlint : config.toolGlint;
   }

   /** 物品通道（手持/展示框/掉落）该受哪个描边开关控制：盔甲件（含马/狼/鹦鹉螺铠等 body 槽）恒走盔甲开关。 */
   public static boolean outlineEnabledFor(ItemStack stack) {
      OutlineConfig config = OutlineConfig.INSTANCE;
      return isArmorItem(stack) ? config.armorEnabled : config.outlineEnabled;
   }

   /** GUI 图标通道同样盔甲优先：盔甲图标受盔甲开关控制，其余图标走图标开关。 */
   public static boolean guiEnabledFor(ItemStack stack) {
      OutlineConfig config = OutlineConfig.INSTANCE;
      return isArmorItem(stack) ? config.armorEnabled : config.guiEnabled;
   }

   /**
    * 物品通道与 GUI 图标通道共用的门控：通道开关放行、上下文命中、非阴影、非空，且“带附魔流光或已在白名单”。
    * 三个通道（手持/世界展示/GUI）的差别只在开关取哪个字段、上下文怎么判，剩下这一串条件完全一致。
    */
   public static boolean gateOpen(boolean enabled, boolean contextMatches, ItemStack stack, boolean hasGlint) {
      return enabled && contextMatches && !IrisCompat.isShadowPass() && !stack.isEmpty()
          && (hasGlint || whitelisted(stack));
   }

   /**
    * 与 {@code SubmitNodeCollectionMixin.enchantment_outline$fullbrightItem} 同一套满亮规则，供不走 {@code submitItem}
    * 烘焙 quad 通道的特殊模型物品（盾牌/三叉戟）复用：
    * <ul>
    *  <li>手持：关光影满亮，开光影保留真实光照（避免被 Photon bloom 成白光晕）。</li>
    *  <li>展示框/掉落且附魔或白名单：关光影满亮；开光影保留真实光照（与手持一致，避免满亮被 Photon bloom 洗淡）。</li>
    *  <li>其余（如 GUI 图标）：保持传入光照。</li>
    * </ul>
    */
   public static int boostedPackedLight(int packedLight, ItemStack stack, ItemDisplayContext context) {
      if (stack.isEmpty() || IrisCompat.isShadowPass()) {
         return packedLight;
      }
      if (HeldItemOutlineRenderer.shouldOutline(stack, context)) {
         return IrisCompat.isShaderPackInUse() ? packedLight : FULLBRIGHT_LIGHT;
      }
      if (DisplayItemOutlineRenderer.isDisplayContext(context) && (glintOutlinable(stack) || whitelisted(stack))) {
         // 与手持同规则：开光影保留真实光照（避免满亮被 Photon bloom 洗淡，即“只在展示框变淡”的根因）；关光影才满亮保留发光观感。
         return IrisCompat.isShaderPackInUse() ? packedLight : FULLBRIGHT_LIGHT;
      }
      return packedLight;
   }
}
