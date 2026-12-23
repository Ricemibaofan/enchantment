package com.outline.client.render.common.gl;

import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.function.Consumer;
import net.minecraft.client.renderer.rendertype.RenderType;

/**
 * 绕过收集器、直接把一批顶点画进当前帧缓冲。
 *
 * <p>给“必须落在某个精确时机”的几何用：描边环要等 Iris 后链跑完（链尾）才画，收集器那套帧内排序管不到帧末，
 * 只能自己组 buffer 立刻提交。时机由调用方保证，这里不做任何状态判断。
 */
public final class ImmediateGeometry {
   private ImmediateGeometry() {
   }

   public static void draw(RenderType renderType, VertexFormat format, Consumer<VertexConsumer> emitter) {
      try (ByteBufferBuilder bytes = new ByteBufferBuilder(4096)) {
         BufferBuilder builder = new BufferBuilder(bytes, PrimitiveTopology.QUADS, format);
         emitter.accept(builder);
         MeshData mesh = builder.build();
         if (mesh != null) {
            // mesh 已由 try-with-resources 管理，禁止再显式 close（双关闭会抛 already-closed）。
            try (mesh; GpuBuffer vertices = RenderSystem.getDevice().createBuffer(() -> "Enchantment outline immediate vertices", 40, mesh.vertexBuffer())) {
               RenderSystem.AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(mesh.drawState().primitiveTopology());
               renderType.prepare().drawFromBuffer(vertices, indices.getBuffer(mesh.drawState().indexCount()), indices.type(), 0, 0, mesh.drawState().indexCount());
            }
         }
      }
   }
}
