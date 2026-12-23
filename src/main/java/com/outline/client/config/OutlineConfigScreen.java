package com.outline.client.config;

import com.outline.client.config.widget.HexEditBox;
import com.outline.client.config.widget.IconButton;
import com.outline.client.config.widget.Slider;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

/**
 * 设置界面：左侧导航栏 + 右侧可滚动内容列，中间一条竖直分隔线。侧边栏按设置类别分为「轮廓」「厚度」「颜色」三页；
 * 页内再按分组标题排版。标题不可折叠；图标只有开关与颜色，厚度复用工具厚度。内容溢出时右侧显示可拖动滚动条；
 * 没有"完成"按钮，按 Esc 关闭即保存。
 */
public class OutlineConfigScreen extends Screen {
   private static final Pattern HEX_TYPING_FILTER = Pattern.compile("^#[0-9a-fA-F]{0,6}$");
   private static final int HEX_COLOR_INCOMPLETE = -43691;
   private static final int HEX_COLOR_COMPLETE = -1;
   /** 左侧导航栏宽度与按钮尺寸。 */
   private static final int SIDE_MARGIN = 12;
   private static final int SIDEBAR_W = 96;
   private static final int TAB_BTN_H = 20;
   private static final int TAB_BTN_GAP = 6;
   /** 侧边栏与右侧内容列的间距（分隔线居中）。 */
   private static final int CONTENT_GAP = 20;
   /** 控件标准高度，所有控件行共用。 */
   private static final int CTRL_H = 16;
   private static final int ROW_H = 20;
   /** 每个分类标题上方留白（分类内首个标题除外）。 */
   private static final int SECTION_GAP = 10;
   /** 控件行标签相对分类标题的缩进，用来体现层级。 */
   private static final int CONTROL_INDENT = 12;
   /** 颜色控件簇总宽（十六进制框 + 取色器 + 重置）。 */
   private static final int COLOR_W = 140;
   private static final int COLOR_FRAME_W = 48;
   private static final int COLOR_FRAME_H = 16;
   private static final int COLOR_PICKER_OFFSET = 52;
   private static final int COLOR_PICKER_SIZE = 16;
   private static final int COLOR_RESET_OFFSET = 74;
   /** 开关按钮宽度：与颜色行的重置按钮等宽。 */
   private static final int TOGGLE_W = COLOR_W - COLOR_RESET_OFFSET;
   /** 厚度行控件簇：滑杆 + 紧凑重置按钮，整体右对齐。 */
   private static final int THICK_SLIDER_W = 90;
   private static final int THICK_RESET_W = 34;
   private static final int THICK_GAP = 4;
   private static final int THICK_CLUSTER_W = THICK_SLIDER_W + THICK_GAP + THICK_RESET_W;
   /** 重置按钮恢复的默认厚度（与 OutlineConfig 默认值一致）。 */
   private static final int THICKNESS_DEFAULT_PERCENT = 50;
   /** 滚动条宽度与距窗口右缘的间距。 */
   private static final int SCROLLBAR_W = 4;
   private static final int SCROLLBAR_MARGIN = 3;
   private static final int MIN_THUMB_H = 14;
   private final OutlineConfig config;
   @Nullable
   private final Screen parent;
   private Tab tab = Tab.OUTLINE;
   private final List<HexEditBox> hexBoxes = new ArrayList<>();
   /** 当前分类的内容行（分类标题与控件行按显示顺序混排）。 */
   private final List<Row> rows = new ArrayList<>();
   /** 所有内容控件及其所属行、行内纵向偏移。 */
   private final List<Bound> bindings = new ArrayList<>();
   /** 当前滚动偏移（像素），布局时钳制到 {@code [0, maxScroll]}。 */
   private int scroll;
   private int maxScroll;
   private boolean draggingBar;

   private OutlineConfigScreen(@Nullable Screen parent) {
      super(Component.translatable("screen.enchantment-outline.config.title"));
      this.config = OutlineConfig.INSTANCE;
      this.parent = parent;
   }

   public static void open() {
      Minecraft.getInstance().setScreenAndShow(new OutlineConfigScreen(null));
   }

   /**
    * Mod Menu 的「配置」入口：与 {@link #open()} 同一个界面，区别只在于带上 {@code parent}
    * ——关闭后回 Mod Menu，而不是直接回游戏（由 {@link #onClose()} 负责弹回）。
    */
   public static Screen create(@Nullable Screen parent) {
      return new OutlineConfigScreen(parent);
   }

   // ---- 几何辅助 ----

   /** 侧边栏与内容列的顶部（紧贴标题下方）。 */
   private int railTopY() {
      return 34;
   }

   /** 滚动可视区顶部（内容列顶部），滚动条与裁剪共用。 */
   private int viewTop() {
      return this.railTopY();
   }

   /** 滚动可视区底部（不含）；没有完成按钮，因此贴近窗口底部。 */
   private int viewBottom() {
      return this.height - 8;
   }

   /** 侧边栏左缘。 */
   private int sidebarX() {
      return SIDE_MARGIN;
   }

   private int sidebarBtnY(int index) {
      return this.railTopY() + index * (TAB_BTN_H + TAB_BTN_GAP);
   }

   private int contentX() {
      return SIDE_MARGIN + SIDEBAR_W + CONTENT_GAP;
   }

   /** 控件右对齐所贴的右内缘（为滚动条留出空隙）。 */
   private int rightEdge() {
      return this.width - SIDE_MARGIN;
   }

   private int labelX() {
      return this.contentX();
   }

   private int toggleX() {
      return this.rightEdge() - TOGGLE_W;
   }

   private int colorX() {
      return this.rightEdge() - COLOR_W;
   }

   private int thicknessX() {
      return this.rightEdge() - THICK_CLUSTER_W;
   }

   private int thicknessResetX() {
      return this.thicknessX() + THICK_SLIDER_W + THICK_GAP;
   }

   private int scrollbarLeft() {
      return this.width - SCROLLBAR_MARGIN - SCROLLBAR_W;
   }

   private int scrollbarRight() {
      return this.width - SCROLLBAR_MARGIN;
   }

   // ---- 控件构建 ----

   protected void init() {
      this.rows.clear();
      this.bindings.clear();
      this.hexBoxes.clear();
      for (int i = 0; i < Tab.VALUES.length; ++i) {
         Tab t = Tab.VALUES[i];
         Button tabButton = Button.builder(Component.translatable("screen.enchantment-outline.config.tab." + t.key), (b) -> this.switchTab(t)).bounds(this.sidebarX(), this.sidebarBtnY(i), SIDEBAR_W, TAB_BTN_H).build();
         if (t == this.tab) {
            // 用原版按钮的“高亮”精灵表示当前选中页。
            tabButton.setOverrideRenderHighlightedSprite(() -> true);
         }
         this.addRenderableWidget(tabButton);
      }

      switch (this.tab) {
         case OUTLINE -> this.buildOutline();
         case THICKNESS -> this.buildThickness();
         case COLOR -> this.buildColor();
      }

      this.layout();
   }

   /** 轮廓分类：各分组开关 + 白名单、显示模式。 */
   private void buildOutline() {
      this.beginSection("tools");
      this.addToggle(label("outline_enabled"), () -> this.config.outlineEnabled, (v) -> this.config.outlineEnabled = v);
      this.addToggle(label("glint"), () -> this.config.toolGlint, (v) -> this.config.toolGlint = v);
      this.beginSection("armor");
      this.addToggle(label("outline_enabled"), () -> this.config.armorEnabled, (v) -> this.config.armorEnabled = v);
      this.addToggle(label("glint"), () -> this.config.armorGlint, (v) -> this.config.armorGlint = v);
      this.beginSection("icons");
      this.addToggle(label("outline_enabled"), () -> this.config.guiEnabled, (v) -> this.config.guiEnabled = v);
      this.beginSection("general");
      this.addToggle(label("outline_enabled"), () -> this.config.generalEnabled, (v) -> this.config.generalEnabled = v);
      int whitelist = this.addControlRow(label("whitelist"), false);
      this.bind(whitelist, Button.builder(Component.translatable("screen.enchantment-outline.config.whitelist.open"), (b) -> WhitelistScreen.open(this)).bounds(this.toggleX(), 0, TOGGLE_W, CTRL_H).build(), 0);
      int display = this.addControlRow(label("display"), false);
      this.bind(display, Button.builder(this.displayValueLabel(), (b) -> {
         this.config.displayMode = "all".equals(this.config.displayMode) ? "self" : "all";
         b.setMessage(this.displayValueLabel());
      }).bounds(this.toggleX(), 0, TOGGLE_W, CTRL_H).build(), 0);
   }

   /** 厚度分类：工具 / 盔甲 / 通用物品各自独立的厚度滑杆（图标复用工具厚度）。 */
   private void buildThickness() {
      this.beginSection("tools");
      this.addPercent(label("thickness"), this.config.outlinePercent, (v) -> this.config.outlinePercent = v);
      this.beginSection("armor");
      this.addPercent(label("thickness"), this.config.armorPercent, (v) -> this.config.armorPercent = v);
      this.beginSection("general");
      this.addPercent(label("thickness"), this.config.generalPercent, (v) -> this.config.generalPercent = v);
   }

   /** 颜色分类：四组独立 RGB 取色器、各自彩虹模式与共享的彩虹速度。 */
   private void buildColor() {
      this.beginSection("tools");
      this.addColor(Component.translatable("screen.enchantment-outline.config.color"), this.config.colorHex, "#D088FC", (v) -> this.config.colorHex = v);
      this.addRainbow(label("rainbow"), () -> this.config.rainbowMode, (v) -> this.config.rainbowMode = v);
      this.beginSection("armor");
      this.addColor(Component.translatable("screen.enchantment-outline.config.color"), this.config.armorColorHex, "#D088FC", (v) -> this.config.armorColorHex = v);
      this.addRainbow(label("rainbow"), () -> this.config.armorRainbowMode, (v) -> this.config.armorRainbowMode = v);
      this.beginSection("icons");
      this.addColor(Component.translatable("screen.enchantment-outline.config.color"), this.config.guiColorHex, "#D088FC", (v) -> this.config.guiColorHex = v);
      this.addRainbow(label("rainbow"), () -> this.config.guiRainbowMode, (v) -> this.config.guiRainbowMode = v);
      this.beginSection("general");
      this.addColor(Component.translatable("screen.enchantment-outline.config.color"), this.config.generalColorHex, "#FFF3A5", (v) -> this.config.generalColorHex = v);
      this.addRainbow(label("rainbow"), () -> this.config.generalRainbowMode, (v) -> this.config.generalRainbowMode = v);
      int speed = this.addControlRow(label("speed"), false);
      // 速度滑杆与其余按钮（彩虹模式开关等）同宽同右缘（TOGGLE_W），颜色页各控件对齐成一列。
      this.bind(speed, new Slider(this.toggleX(), 0, TOGGLE_W, CTRL_H, 0.01, 1.0, this.config.rainbowSpeed, (v) -> String.format(Locale.ROOT, "%.0f%%", v * 100.0), (v) -> this.config.rainbowSpeed = (float)v), 0);
   }

   // ---- 行与控件构建 ----

   /** 新增一个分类标题行（纯标签，不可交互）。 */
   private void beginSection(String key) {
      this.rows.add(new Row(sectionTitle(key), true, false));
   }

   private int addControlRow(Component label, boolean color) {
      int idx = this.rows.size();
      this.rows.add(new Row(label, false, color));
      return idx;
   }

   /** 把控件绑定到指定行：加入屏幕，位置由 {@link #layout()} 统一决定。 */
   private void bind(int row, AbstractWidget widget, int dy) {
      widget.setY(0);
      this.addRenderableWidget(widget);
      this.bindings.add(new Bound(widget, row, dy));
   }

   private void addToggle(Component label, BoolGetter get, Consumer<Boolean> set) {
      int idx = this.addControlRow(label, false);
      this.bind(idx, Button.builder(toggleLabel(get.get()), (b) -> {
         set.accept(!get.get());
         b.setMessage(toggleLabel(get.get()));
      }).bounds(this.toggleX(), 0, TOGGLE_W, CTRL_H).build(), 0);
   }

   private void addPercent(Component label, int percent, Consumer<Integer> set) {
      int idx = this.addControlRow(label, false);
      Slider slider = new Slider(this.thicknessX(), 0, THICK_SLIDER_W, CTRL_H, 0.0, (double)OutlineConfig.MAX_THICKNESS_PERCENT, percent, (v) -> Math.round(v) + "%", (v) -> set.accept((int)Math.round(v)));
      this.bind(idx, slider, 0);
      this.bind(idx, Button.builder(Component.translatable("screen.enchantment-outline.config.reset"), (b) -> slider.setNumber(THICKNESS_DEFAULT_PERCENT)).bounds(this.thicknessResetX(), 0, THICK_RESET_W, CTRL_H).build(), 0);
   }

   private void addRainbow(Component label, StringGetter get, Consumer<String> set) {
      int idx = this.addControlRow(label, false);
      this.bind(idx, Button.builder(rainbowValueLabel(get.get()), (b) -> {
         set.accept("off".equals(get.get()) ? "global" : "off");
         b.setMessage(rainbowValueLabel(get.get()));
      }).bounds(this.toggleX(), 0, TOGGLE_W, CTRL_H).build(), 0);
   }

   /** 颜色控件簇：十六进制输入框 + 取色按钮 + 重置按钮同占一行（仅输入框下移几像素）。 */
   private void addColor(Component label, String initial, String defaultHex, Consumer<String> set) {
      int idx = this.addControlRow(label, true);
      HexEditBox box = new HexEditBox(this.font, this.colorX() + 5, 0, 38, 8, Component.literal("Color"));
      box.setBordered(false);
      box.setMaxLength(7);
      box.setValue(initial);
      box.setTextColor(HEX_COLOR_COMPLETE);
      box.setFilter((s) -> {
         if (!s.isEmpty() && !HEX_TYPING_FILTER.matcher(s).matches()) {
            if (s.length() != 1) {
               return false;
            } else {
               char c = s.charAt(0);
               return c == '#' || box.getValue().startsWith("#") && Character.digit(c, 16) >= 0;
            }
         } else {
            return true;
         }
      });
      box.setResponder((value) -> {
         boolean complete = OutlineConfig.isHexColor(value);
         box.setTextColor(complete ? HEX_COLOR_COMPLETE : HEX_COLOR_INCOMPLETE);
         if (complete) {
            set.accept(value.toUpperCase(Locale.ROOT));
         }

      });
      this.hexBoxes.add(box);
      this.bind(idx, box, 4);
      this.bind(idx, new IconButton(this.colorX() + COLOR_PICKER_OFFSET, 0, COLOR_PICKER_SIZE,
         (b) -> ColorPickerScreen.open(this, box.getValue(), box::setValue)), 0);
      this.bind(idx, Button.builder(Component.translatable("screen.enchantment-outline.config.reset_color"), (b) -> box.setValue(defaultHex)).bounds(this.colorX() + COLOR_RESET_OFFSET, 0, COLOR_W - COLOR_RESET_OFFSET, CTRL_H).build(), 0);
   }

   private void switchTab(Tab target) {
      if (target != this.tab) {
         this.tab = target;
         this.scroll = 0;
         this.rebuildWidgets();
      }

   }

   // ---- 布局与滚动 ----

   /** 重算各行基线 Y、钳制滚动偏移，再重定位并按可视区显隐控件。 */
   private void layout() {
      int cur = this.viewTop();
      boolean seenHeader = false;
      for (int i = 0; i < this.rows.size(); ++i) {
         Row row = this.rows.get(i);
         // 分类之间留空隙，让每组自成一块。
         if (row.header && seenHeader) {
            cur += SECTION_GAP;
         }

         if (row.header) {
            seenHeader = true;
         }

         row.baseY = cur;
         cur += ROW_H;
      }

      int contentHeight = cur - this.viewTop();
      int viewH = Math.max(0, this.viewBottom() - this.viewTop());
      this.maxScroll = Math.max(0, contentHeight - viewH);
      this.scroll = Mth.clamp(this.scroll, 0, this.maxScroll);

      for (Bound b : this.bindings) {
         Row row = this.rows.get(b.row);
         if (row.baseY < 0) {
            b.widget.visible = false;
         } else {
            int y = row.baseY - this.scroll;
            b.widget.setY(y + b.dy);
            b.widget.visible = y + ROW_H >= this.viewTop() && y <= this.viewBottom();
         }
      }

   }

   private void setScroll(int value) {
      this.scroll = Mth.clamp(value, 0, this.maxScroll);
      this.layout();
   }

   private int thumbHeight() {
      int viewH = Math.max(1, this.viewBottom() - this.viewTop());
      int total = viewH + this.maxScroll;
      int h = total > 0 ? viewH * viewH / total : viewH;
      return Mth.clamp(h, Math.min(MIN_THUMB_H, viewH), viewH);
   }

   private int thumbTop() {
      int viewH = this.viewBottom() - this.viewTop();
      int track = Math.max(1, viewH - this.thumbHeight());
      int offset = this.maxScroll > 0 ? (int)((long)track * this.scroll / this.maxScroll) : 0;
      return this.viewTop() + offset;
   }

   private boolean overScrollbar(double mx, double my) {
      return mx >= this.scrollbarLeft() - 2 && mx <= this.scrollbarRight() + 2 && my >= this.viewTop() && my <= this.viewBottom();
   }

   private boolean inViewport(double mx, double my) {
      return mx >= this.contentX() - CONTENT_GAP / 2 && my >= this.viewTop() && my <= this.viewBottom();
   }

   private void scrollFromPointer(double mouseY) {
      int viewH = this.viewBottom() - this.viewTop();
      int track = Math.max(1, viewH - this.thumbHeight());
      double frac = (mouseY - this.viewTop() - this.thumbHeight() / 2.0) / (double)track;
      this.setScroll((int)Math.round(frac * this.maxScroll));
   }

   public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      if (this.maxScroll > 0 && (this.inViewport(mouseX, mouseY) || this.overScrollbar(mouseX, mouseY))) {
         this.setScroll((int)(this.scroll - scrollY * (double)ROW_H));
         return true;
      } else {
         return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
      }
   }

   public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
      if (this.maxScroll > 0 && this.overScrollbar(event.x(), event.y())) {
         this.draggingBar = true;
         this.scrollFromPointer(event.y());
         return true;
      } else {
         return super.mouseClicked(event, doubled);
      }
   }

   public boolean mouseReleased(MouseButtonEvent event) {
      this.draggingBar = false;
      return super.mouseReleased(event);
   }

   public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
      if (this.draggingBar) {
         this.scrollFromPointer(event.y());
         return true;
      } else {
         return super.mouseDragged(event, deltaX, deltaY);
      }
   }

   // ---- 文本标签 ----

   private static Component sectionTitle(String key) {
      return Component.translatable("screen.enchantment-outline.config.section." + key);
   }

   private static Component label(String key) {
      return Component.translatable("screen.enchantment-outline.config.label." + key);
   }

   private static Component toggleLabel(boolean on) {
      return Component.translatable(on ? "options.on" : "options.off").withStyle(on ? ChatFormatting.GREEN : ChatFormatting.RED);
   }

   private static Component rainbowValueLabel(String mode) {
      return Component.translatable("screen.enchantment-outline.rainbow." + mode).withStyle("global".equals(mode) ? ChatFormatting.GREEN : ChatFormatting.RED);
   }

   private Component displayValueLabel() {
      return Component.translatable("screen.enchantment-outline.display." + this.config.displayMode);
   }

   // ---- 十六进制输入框的事件透传 ----

   public boolean keyPressed(KeyEvent event) {
      for (HexEditBox box : this.hexBoxes) {
         if (box.isVisible() && box.keyPressed(event)) {
            return true;
         }
      }

      return super.keyPressed(event);
   }

   public boolean charTyped(CharacterEvent event) {
      for (HexEditBox box : this.hexBoxes) {
         if (box.isVisible() && box.charTyped(event)) {
            return true;
         }
      }

      return super.charTyped(event);
   }

   public void onClose() {
      this.config.save();
      if (this.minecraft != null) {
         this.minecraft.setScreenAndShow(this.parent);
      }
   }

   // ---- 渲染 ----

   public void extractBackground(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
      this.extractTransparentBackground(guiGraphics);
      this.layout();
      int dividerX = this.contentX() - CONTENT_GAP / 2;
      guiGraphics.fill(dividerX, this.viewTop() - 6, dividerX + 1, this.viewBottom(), 0x80FFFFFF);

      // 颜色行的底框画在输入框/按钮之下，且只画可见行。
      for (int i = 0; i < this.rows.size(); ++i) {
         Row row = this.rows.get(i);
         if (!row.color || row.baseY < 0) {
            continue;
         }

         int top = row.baseY - this.scroll;
         if (top + COLOR_FRAME_H < this.viewTop() || top > this.viewBottom()) {
            continue;
         }

         int boxX = this.colorX();
         guiGraphics.fill(boxX, top, boxX + COLOR_FRAME_W, top + COLOR_FRAME_H, -16777216);
         guiGraphics.outline(boxX, top, COLOR_FRAME_W, COLOR_FRAME_H, -1);
      }

   }

   public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
      super.extractRenderState(graphics, mouseX, mouseY, partialTick);
      graphics.centeredText(this.font, this.title, (this.contentX() + this.rightEdge()) / 2, 12, -1);
      int textOffset = CTRL_H / 2 - this.font.lineHeight / 2;
      for (int i = 0; i < this.rows.size(); ++i) {
         Row row = this.rows.get(i);
         if (row.baseY < 0) {
            continue;
         }

         int y = row.baseY - this.scroll;
         if (y + ROW_H < this.viewTop() || y > this.viewBottom()) {
            continue;
         }

         if (row.header) {
            // 分类标题：左对齐 + 强调色，无折叠控件。
            graphics.text(this.font, row.text, this.labelX(), y + textOffset, 0xFFD088FC, false);
         } else {
            // 控件标签相对标题缩进，控件本身仍右对齐。
            graphics.text(this.font, row.text, this.labelX() + CONTROL_INDENT, y + textOffset, -1, false);
         }
      }

      this.drawScrollbar(graphics);
   }

   private void drawScrollbar(GuiGraphicsExtractor graphics) {
      if (this.maxScroll <= 0) {
         return;
      }

      int left = this.scrollbarLeft();
      int right = this.scrollbarRight();
      graphics.fill(left, this.viewTop(), right, this.viewBottom(), 0x40000000);
      int top = this.thumbTop();
      graphics.fill(left, top, right, top + this.thumbHeight(), this.draggingBar ? 0xFFD088FC : 0xB0FFFFFF);
   }

   public boolean isPauseScreen() {
      return false;
   }

   // ---- 模型类型 ----

   /** 一行内容：分类标题，或带控件的控件行。 */
   private static final class Row {
      final Component text;
      final boolean header;
      final boolean color;
      int baseY = -1;

      Row(Component text, boolean header, boolean color) {
         this.text = text;
         this.header = header;
         this.color = color;
      }
   }

   /** 内容控件：所属行与行内偏移（十六进制框略低几像素）。 */
   private record Bound(AbstractWidget widget, int row, int dy) {
   }

   private enum Tab {
      OUTLINE("outline"),
      THICKNESS("thickness"),
      COLOR("color");

      static final Tab[] VALUES = values();
      final String key;

      Tab(String key) {
         this.key = key;
      }
   }

   private interface BoolGetter {
      boolean get();
   }

   private interface StringGetter {
      String get();
   }
}
