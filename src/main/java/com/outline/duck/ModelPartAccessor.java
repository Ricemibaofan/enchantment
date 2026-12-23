package com.outline.duck;

import java.util.List;
import java.util.Map;
import net.minecraft.client.model.geom.ModelPart;

/** 读取 {@link ModelPart} 私有的 cube 列表与子零件表，用于克隆并加厚盔甲模型。 */
public interface ModelPartAccessor {
   List<ModelPart.Cube> enchantment_outline$cubes();

   Map<String, ModelPart> enchantment_outline$children();
}
