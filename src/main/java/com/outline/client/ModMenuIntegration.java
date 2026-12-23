package com.outline.client;

import com.outline.client.config.OutlineConfigScreen;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Mod Menu 入口：由 {@code fabric.mod.json} 的 {@code "modmenu"} 入口注册，让 Mod Menu 显示「配置」按钮并打开
 * {@link OutlineConfigScreen}（关闭后返回 Mod Menu）。Mod Menu 是可选依赖，缺失时没有任何东西加载此类，
 * 快捷键（{@code ModKeyMappings} → {@link OutlineConfigScreen#open()}）照旧能打开设置。
 */
public final class ModMenuIntegration implements ModMenuApi {
   @Override
   public ConfigScreenFactory<?> getModConfigScreenFactory() {
      return OutlineConfigScreen::create;
   }
}
