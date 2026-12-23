package com.outline.client.render.common.stage;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;

/** 对 Iris 的反射桥接：Iris 存在时才能读取阴影通道状态、映射 shader key 管线。 */
public final class IrisCompat {
   private static final Object API;
   private static final MethodHandle IS_RENDERING_SHADOW_PASS;
   private static final MethodHandle IS_SHADER_PACK_IN_USE;
   private static final Object HAND_RENDERER;
   private static final MethodHandle HAND_IS_ACTIVE;
   private static final MethodHandle HAND_IS_RENDERING_SOLID;

   private IrisCompat() {
   }

   public static boolean isShadowPass() {
      return invokeBool(IS_RENDERING_SHADOW_PASS);
   }

   public static boolean isShaderPackInUse() {
      return invokeBool(IS_SHADER_PACK_IN_USE);
   }

   /** 本帧 Iris 是否正在走手部半透明通道（是则手持描边交给主重放，不另起一批）。 */
   public static boolean isHandTranslucentPass() {
      if (HAND_RENDERER != null && HAND_IS_ACTIVE != null && HAND_IS_RENDERING_SOLID != null) {
         try {
            return (Boolean)HAND_IS_ACTIVE.invoke(HAND_RENDERER) && !(Boolean)HAND_IS_RENDERING_SOLID.invoke(HAND_RENDERER);
         } catch (Throwable ignored) {
            return false;
         }
      } else {
         return false;
      }
   }

   public static boolean assignPipeline(RenderPipeline pipeline, String shaderKeyName) {
      try {
         Class<?> pipelines = Class.forName("net.irisshaders.iris.pipeline.IrisPipelines");
         Class<?> shaderKey = Class.forName("net.irisshaders.iris.pipeline.programs.ShaderKey");
         Object key = null;
         for (Object constant : shaderKey.getEnumConstants()) {
            if (((Enum<?>) constant).name().equals(shaderKeyName)) {
               key = constant;
               break;
            }
         }
         if (key == null) {
            return false;
         }
         pipelines.getMethod("assignPipeline", RenderPipeline.class, shaderKey).invoke((Object)null, pipeline, key);
         return true;
      } catch (Throwable ignored) {
         return false;
      }
   }

   private static boolean invokeBool(MethodHandle handle) {
      if (API != null && handle != null) {
         try {
            return (Boolean)handle.invoke(API);
         } catch (Throwable ignored) {
            return false;
         }
      } else {
         return false;
      }
   }

   /**
    * 把 {@link Method} 一次性烘成 {@link MethodHandle}。阴影通道/光影开关这两个查询在<b>每帧每个被描边的物品</b>上
    * 都要跑，而 {@code Method.invoke} 每回都先做一次访问权限校验；句柄只需建立一次，之后 JIT 能直接内联调用点。
    * 建立失败（拿不到句柄）等同没装 Iris：返回 {@code null}，{@link #invokeBool} 自然退回 {@code false}。
    */
   private static MethodHandle handle(Method method) {
      if (method == null) {
         return null;
      }
      try {
         method.setAccessible(true);
         return MethodHandles.lookup().unreflect(method);
      } catch (Throwable ignored) {
         return null;
      }
   }

   static {
      Object api = null;
      Method shadow = null;
      Method inUse = null;

      try {
         Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
         api = apiClass.getMethod("getInstance").invoke((Object)null);
         shadow = apiClass.getMethod("isRenderingShadowPass");
         inUse = apiClass.getMethod("isShaderPackInUse");
      } catch (Throwable ignored) {
      }

      API = api;
      IS_RENDERING_SHADOW_PASS = handle(shadow);
      IS_SHADER_PACK_IN_USE = handle(inUse);
      Object handRenderer = null;
      Method handIsActive = null;
      Method handIsRenderingSolid = null;

      try {
         Class<?> hr = Class.forName("net.irisshaders.iris.pathways.HandRenderer");
         handRenderer = hr.getField("INSTANCE").get((Object)null);
         handIsActive = hr.getMethod("isActive");
         handIsRenderingSolid = hr.getMethod("isRenderingSolid");
      } catch (Throwable ignored) {
      }

      HAND_RENDERER = handRenderer;
      HAND_IS_ACTIVE = handle(handIsActive);
      HAND_IS_RENDERING_SOLID = handle(handIsRenderingSolid);
   }
}
