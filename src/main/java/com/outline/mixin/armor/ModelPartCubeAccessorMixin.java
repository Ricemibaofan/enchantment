package com.outline.mixin.armor;

import com.outline.duck.CubeAccessor;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelPart.Cube.class)
public class ModelPartCubeAccessorMixin implements CubeAccessor {
   @Unique
   private int enchantment_outline$u;
   @Unique
   private int enchantment_outline$v;
   @Unique
   private float enchantment_outline$extraX;
   @Unique
   private float enchantment_outline$extraY;
   @Unique
   private float enchantment_outline$extraZ;
   @Unique
   private boolean enchantment_outline$mirror;
   @Unique
   private float enchantment_outline$textureWidth;
   @Unique
   private float enchantment_outline$textureHeight;
   @Unique
   private Set<Direction> enchantment_outline$directions;

   @Inject(method = "<init>", at = @At("RETURN"))
   private void enchantment_outline$storeParams(
      int u,
      int v,
      float x,
      float y,
      float z,
      float sizeX,
      float sizeY,
      float sizeZ,
      float extraX,
      float extraY,
      float extraZ,
      boolean mirror,
      float textureWidth,
      float textureHeight,
      Set<Direction> sides,
      CallbackInfo ci
   ) {
      this.enchantment_outline$u = u;
      this.enchantment_outline$v = v;
      this.enchantment_outline$extraX = extraX;
      this.enchantment_outline$extraY = extraY;
      this.enchantment_outline$extraZ = extraZ;
      this.enchantment_outline$mirror = mirror;
      this.enchantment_outline$textureWidth = textureWidth;
      this.enchantment_outline$textureHeight = textureHeight;
      this.enchantment_outline$directions = new HashSet<>(sides);
   }

   @Override
   public int enchantment_outline$u() {
      return this.enchantment_outline$u;
   }

   @Override
   public int enchantment_outline$v() {
      return this.enchantment_outline$v;
   }

   @Override
   public float enchantment_outline$extraX() {
      return this.enchantment_outline$extraX;
   }

   @Override
   public float enchantment_outline$extraY() {
      return this.enchantment_outline$extraY;
   }

   @Override
   public float enchantment_outline$extraZ() {
      return this.enchantment_outline$extraZ;
   }

   @Override
   public boolean enchantment_outline$mirror() {
      return this.enchantment_outline$mirror;
   }

   @Override
   public float enchantment_outline$textureWidth() {
      return this.enchantment_outline$textureWidth;
   }

   @Override
   public float enchantment_outline$textureHeight() {
      return this.enchantment_outline$textureHeight;
   }

   @Override
   public Set<Direction> enchantment_outline$directions() {
      return new HashSet<>(this.enchantment_outline$directions);
   }
}
