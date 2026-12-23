package com.outline.client.render.common;
import com.outline.client.render.common.rule.OutlineStyle;
import net.minecraft.world.item.ItemStack;

/** Matrix axis 3: which geometry bucket produced the outline (decided from the item, never from GL state). */
public enum OutlineCategory {
   /** Armor pieces (chestplate / helmet / leggings / boots and their entity counterparts). */
   ARMOR,
   /** Tools and weapons: every outlined item that is neither armor nor a whitelisted plain item. */
   TOOL,
   /** Compatibility layer: whitelisted plain items, i.e. pack made 2D items draw as 3D (totem like). */
   PACK3D;

   public static OutlineCategory of(ItemStack stack) {
      if (OutlineStyle.isArmorItem(stack)) {
         return ARMOR;
      }
      return OutlineStyle.isGeneral(stack) ? PACK3D : TOOL;
   }
}
