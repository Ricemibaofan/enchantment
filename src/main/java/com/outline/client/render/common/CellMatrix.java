package com.outline.client.render.common;

import com.outline.client.render.no_shader.first_person.NoShaderFirstArmor;
import com.outline.client.render.no_shader.first_person.NoShaderFirstTool;
import com.outline.client.render.no_shader.first_person.NoShaderFirstPack3d;
import com.outline.client.render.no_shader.third_person.NoShaderThirdArmor;
import com.outline.client.render.no_shader.third_person.NoShaderThirdTool;
import com.outline.client.render.no_shader.third_person.NoShaderThirdPack3d;
import com.outline.client.render.with_shader.first_person.ShaderFirstArmor;
import com.outline.client.render.with_shader.first_person.ShaderFirstTool;
import com.outline.client.render.with_shader.first_person.ShaderFirstPack3d;
import com.outline.client.render.with_shader.held_in_world.ShaderHeldArmor;
import com.outline.client.render.with_shader.held_in_world.ShaderHeldTool;
import com.outline.client.render.with_shader.held_in_world.ShaderHeldPack3d;
import com.outline.client.render.with_shader.third_person.ShaderThirdArmor;
import com.outline.client.render.with_shader.third_person.ShaderThirdTool;
import com.outline.client.render.with_shader.third_person.ShaderThirdPack3d;
import net.minecraft.world.item.ItemStack;

/**
 * 渲染轮廓层的分派表：光影开关（{@link PassMode}）× 落点（{@link PassView}）× 门类（{@link OutlineCategory}）。
 *
 * <p>每一格各自是一个只声明「这一格怎么落像素」的薄类（环用哪条可见性 / 哪条管线、要不要重绘本体），
 * 排序 / 多层合并 / 深度偏置仍由共用循环与通道类管。修某一格的观感问题只动那个文件，
 * 不会连带改掉其他视角；新增光影兼容问题也能直接定位到「哪一格」而不是在公共代码里加分支。
 *
 * <p>落点轴有第三格只存在于开光影一侧：{@link PassView#HELD_IN_WORLD}（自己第二 / 三人称手持）需要与第一人称
 * 同一份「链前 · 进 G-buffer」配方，但相机是世界相机，所以另立一格而不是复用 {@code FIRST_PERSON}。
 * 关光影没有后链可躲，那一格与 {@code THIRD_PERSON} 是同一时机，直接并到第三人称那三格上。
 */
public final class CellMatrix {
   private CellMatrix() {
   }

   public static OutlineCategory categoryOf(ItemStack stack) {
      return OutlineCategory.of(stack);
   }

   /** World / in-place replay cell: called by the shared painter loop for one entry. */
   public static void paint(PassMode mode, PassView view, OutlineCategory category, OutlineQueue.Entry entry, boolean skipHull) {
      switch (mode) {
         case SHADER -> {
            switch (view) {
               case FIRST_PERSON -> {
                  switch (category) {
                     case ARMOR -> ShaderFirstArmor.paint(entry, skipHull);
                     case TOOL -> ShaderFirstTool.paint(entry, skipHull);
                     case PACK3D -> ShaderFirstPack3d.paint(entry, skipHull);
                  }
               }
               // 链前 · 世界相机（自己第二 / 三人称手持）：与第一人称同一份「进 G-buffer 吃后链」的配方。
               case HELD_IN_WORLD -> {
                  switch (category) {
                     case ARMOR -> ShaderHeldArmor.paint(entry, skipHull);
                     case TOOL -> ShaderHeldTool.paint(entry, skipHull);
                     case PACK3D -> ShaderHeldPack3d.paint(entry, skipHull);
                  }
               }
               // 链尾（展示框 / 掉落 / 别人手持）：原始色直出，不吃后链。
               case THIRD_PERSON -> {
                  switch (category) {
                     case ARMOR -> ShaderThirdArmor.paint(entry, skipHull);
                     case TOOL -> ShaderThirdTool.paint(entry, skipHull);
                     case PACK3D -> ShaderThirdPack3d.paint(entry, skipHull);
                  }
               }
            }
         }
         case NO_SHADER -> {
            if (view == PassView.FIRST_PERSON) {
               switch (category) {
                  case ARMOR -> NoShaderFirstArmor.paint(entry, skipHull);
                  case TOOL -> NoShaderFirstTool.paint(entry, skipHull);
                  case PACK3D -> NoShaderFirstPack3d.paint(entry, skipHull);
               }
            } else {
               // HELD_IN_WORLD 与 THIRD_PERSON 在关光影下是同一时机（{@code OutlineQueue#drawWorld} 把两张表
               // 并成一份画家顺序在同一刻重放），无需第三格配方。
               switch (category) {
                  case ARMOR -> NoShaderThirdArmor.paint(entry, skipHull);
                  case TOOL -> NoShaderThirdTool.paint(entry, skipHull);
                  case PACK3D -> NoShaderThirdPack3d.paint(entry, skipHull);
               }
            }
         }
      }
   }
}
