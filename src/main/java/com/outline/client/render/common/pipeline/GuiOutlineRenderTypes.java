package com.outline.client.render.common.pipeline;

import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.outline.client.render.common.stage.IrisCompat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

/** GUI 特殊模型轮廓（三叉戟/盾牌等图标）专用的自定义管线：放大的平面剪影，不测深度。 */
public final class GuiOutlineRenderTypes {
   private static final RenderPipeline GUI_MODEL_OUTLINE_PIPELINE;
   private static final Map<Identifier, RenderType> GUI_MODEL_OUTLINE;

   private GuiOutlineRenderTypes() {
   }

   /** GUI 图标描边：平面剪影，深度恒通过、不写深度，贴图当遮罩。 */
   public static RenderType guiModelOutline(Identifier texture) {
      return (RenderType)GUI_MODEL_OUTLINE.computeIfAbsent(texture, (location) -> RenderType.create("enchantment-outline_gui_model_outline", RenderSetup.builder(GUI_MODEL_OUTLINE_PIPELINE).withTexture("Sampler0", location).createRenderSetup()));
   }

   static {
      GUI_MODEL_OUTLINE_PIPELINE = RenderPipeline.builder(new RenderPipeline.Snippet[]{RenderPipelines.ENTITY_SNIPPET}).withLocation(Identifier.fromNamespaceAndPath("enchantment_outline", "pipeline/gui_model_outline")).withVertexShader("core/position_color").withFragmentShader("core/position_color").withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false)).build();
      GUI_MODEL_OUTLINE = new ConcurrentHashMap<>();
      // Iris 下可能被光影触达的自定义管线必须注册到某个 shader key，否则几何不显示（GUI 剪影走纯 position+color 程序）。
      IrisCompat.assignPipeline(GUI_MODEL_OUTLINE_PIPELINE, "BASIC_COLOR");
   }
}
