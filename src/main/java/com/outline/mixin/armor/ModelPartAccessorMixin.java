package com.outline.mixin.armor;

import com.outline.duck.ModelPartAccessor;
import java.util.List;
import java.util.Map;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ModelPart.class)
public abstract class ModelPartAccessorMixin implements ModelPartAccessor {
   @Shadow
   @Final
   private List<ModelPart.Cube> cubes;

   @Shadow
   @Final
   private Map<String, ModelPart> children;

   @Override
   public List<ModelPart.Cube> enchantment_outline$cubes() {
      return this.cubes;
   }

   @Override
   public Map<String, ModelPart> enchantment_outline$children() {
      return this.children;
   }
}
