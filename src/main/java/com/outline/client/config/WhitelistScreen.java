package com.outline.client.config;

import com.outline.client.render.common.rule.OutlineStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class WhitelistScreen extends Screen {
   /** 每页行数、行高与列表区块的几何参数。 */
   private static final int ROW_HEIGHT = 20;
   private static final int VISIBLE_ROWS = 8;
   private static final int LIST_WIDTH = 280;
   private static final int LIST_TOP = 46;
   private static final int LIST_HEIGHT = ROW_HEIGHT * VISIBLE_ROWS;
   private static final int ICON_SIZE = 16;
   /** 行内三个操作按钮的尺寸与间距。 */
   private static final int ACTION_SIZE = 18;
   private static final int ACTION_GAP = 4;
   /** 建议下拉框：条目数、行高与提示文字停留时长。 */
   private static final int MAX_SUGGESTIONS = 7;
   private static final int SUGGESTION_HEIGHT = 12;
   private static final long FEEDBACK_MS = 1500L;
   /** id 输入框与右侧“添加”按钮共用列表宽度。 */
   private static final int ADD_BTN_W = 60;
   private static final int FIELD_GAP = 4;
   private static final int WIDE_BTN_W = 200;
   /** 列表底色与文本语义色（被豁免名称、成功、错误、计数）。 */
   private static final int COLOR_LIST_BG = -1610612736;
   private static final int COLOR_ROW = 1342177280;
   private static final int COLOR_ROW_HOVER = 822083583;
   private static final int COLOR_FRAME = -7631989;
   private static final int COLOR_NAME = -1;
   private static final int COLOR_NAME_WAIVED = -12150;
   private static final int COLOR_SUCCESS = -12150;
   private static final int COLOR_ERROR = -43691;
   private static final int COLOR_COUNTER = -5592406;
   /** 无自定义颜色时行内色块显示的分组调色板颜色。 */
   private static final int DEFAULT_COLOR_RGB = 0xC020E0;
   /** 行内操作按钮的底板（常态与悬停）。 */
   private static final int COLOR_ACTION_IDLE = 1073741824;
   private static final int COLOR_ACTION_HOVER = 1627389951;
   private static final int COLOR_ACTION_REMOVE_HOVER = 1627349088;
   private final Screen parent;
   private final OutlineConfig config;
   private EditBox idBox;
   private Component feedback;
   private int feedbackColor;
   private long feedbackUntil;
   private int scroll;
   private final List<Row> rows;
   private final List<String> suggestions;
   private int suggestionIndex;

   private WhitelistScreen(Screen parent) {
      super(Component.translatable("screen.enchantment-outline.whitelist.title"));
      this.config = OutlineConfig.INSTANCE;
      this.feedback = Component.empty();
      this.feedbackColor = -43691;
      this.rows = new ArrayList<>();
      this.suggestions = new ArrayList<>();
      this.parent = parent;
   }

   public static void open(Screen parent) {
      Minecraft.getInstance().setScreenAndShow(new WhitelistScreen(parent));
   }

   private int listLeft() {
      return (this.width - LIST_WIDTH) / 2;
   }

   /** 列表区块下方的第一行 Y（id 行略低几像素）。 */
   private int listBottom() {
      return LIST_TOP + LIST_HEIGHT;
   }

   private int inputY() {
      return this.listBottom() + 6;
   }

   private int feedbackY() {
      return this.listBottom() + 34;
   }

   private int addHandY() {
      return this.listBottom() + 50;
   }

   private int doneY() {
      return this.listBottom() + 74;
   }

   protected void init() {
      this.rebuildRows();
      this.idBox = new EditBox(this.font, this.listLeft(), this.inputY(), LIST_WIDTH - ADD_BTN_W - FIELD_GAP, ROW_HEIGHT, Component.translatable("screen.enchantment-outline.whitelist.add_hint"));
      this.idBox.setMaxLength(120);
      this.idBox.setHint(Component.translatable("screen.enchantment-outline.whitelist.add_hint"));
      this.idBox.setResponder(this::updateSuggestions);
      this.addRenderableWidget(this.idBox);
      this.addRenderableWidget(Button.builder(Component.translatable("screen.enchantment-outline.whitelist.add"), (b) -> {
         this.addTyped();
         this.clearFocusRing();
      }).bounds(this.listLeft() + LIST_WIDTH - ADD_BTN_W, this.inputY(), ADD_BTN_W, ROW_HEIGHT).build());
      this.addRenderableWidget(Button.builder(Component.translatable("screen.enchantment-outline.whitelist.add_hand"), (b) -> {
         this.addHeldItem();
         this.clearFocusRing();
      }).bounds((this.width - WIDE_BTN_W) / 2, this.addHandY(), WIDE_BTN_W, ROW_HEIGHT).build());
      this.addRenderableWidget(Button.builder(Component.translatable("gui.done"), (b) -> this.onClose()).bounds((this.width - WIDE_BTN_W) / 2, this.doneY(), WIDE_BTN_W, ROW_HEIGHT).build());
   }

   private void rebuildRows() {
      this.rows.clear();

      for(OutlineConfig.WhitelistEntry entry : this.config.whitelist) {
         Identifier id = Identifier.tryParse(entry.id);
         Item item = id == null ? null : (Item)BuiltInRegistries.ITEM.getOptional(id).orElse(null);
         if (item == null) {
            this.rows.add(new Row(entry, ItemStack.EMPTY, Component.literal(entry.id), false));
         } else {
            ItemStack stack = new ItemStack(item);
            this.rows.add(new Row(entry, stack, stack.getHoverName(), true));
         }
      }

      this.scroll = Math.max(0, Math.min(this.scroll, Math.max(0, this.rows.size() - VISIBLE_ROWS)));
   }

   private void updateSuggestions(String typed) {
      this.suggestions.clear();
      this.suggestionIndex = 0;
      String needle = typed.trim().toLowerCase(Locale.ROOT);
      if (!needle.isEmpty()) {
         List<String> pathMatches = new ArrayList<>();

         for(Identifier id : BuiltInRegistries.ITEM.keySet()) {
            String full = id.toString();
            if (!this.config.isWhitelisted(full)) {
               if (full.startsWith(needle)) {
                  this.suggestions.add(full);
               } else if (id.getPath().startsWith(needle)) {
                  pathMatches.add(full);
               }

               if (this.suggestions.size() >= MAX_SUGGESTIONS) {
                  break;
               }
            }
         }

         for(String match : pathMatches) {
            if (this.suggestions.size() >= MAX_SUGGESTIONS) {
               break;
            }

            this.suggestions.add(match);
         }

         this.suggestions.sort(String::compareTo);
      }
   }

   private void applySuggestion() {
      if (!this.suggestions.isEmpty()) {
         String chosen = (String)this.suggestions.get(Math.floorMod(this.suggestionIndex, this.suggestions.size()));
         this.idBox.setValue(chosen);
         this.idBox.moveCursorToEnd(false);
      }
   }

   private int suggestionsTop() {
      return this.inputY() - this.suggestions.size() * SUGGESTION_HEIGHT - 2;
   }

   private boolean overSuggestions(double mouseX, double mouseY) {
      if (!this.suggestions.isEmpty() && this.idBox.isFocused()) {
         int top = this.suggestionsTop();
         return mouseX >= (double)this.idBox.getX() && mouseX < (double)(this.idBox.getX() + this.idBox.getWidth()) && mouseY >= (double)top && mouseY < (double)(top + this.suggestions.size() * SUGGESTION_HEIGHT);
      } else {
         return false;
      }
   }

   private void addTyped() {
      String raw = this.idBox.getValue().trim().toLowerCase(Locale.ROOT);
      if (!raw.isEmpty()) {
         String normalized = raw.contains(":") ? raw : "minecraft:" + raw;
         Identifier id = Identifier.tryParse(normalized);
         if (id == null) {
            this.feedback("invalid", normalized, COLOR_ERROR);
         } else if (BuiltInRegistries.ITEM.getOptional(id).isEmpty()) {
            this.feedback("unknown", normalized, COLOR_ERROR);
         } else if (this.config.isWhitelisted(normalized)) {
            this.feedback("already", normalized, COLOR_ERROR);
         } else {
            this.config.addToWhitelist(normalized);
            this.idBox.setValue("");
            this.rebuildRows();
            this.scroll = Math.max(0, this.rows.size() - VISIBLE_ROWS);
            this.feedback("added", normalized, COLOR_SUCCESS);
         }
      }
   }

   private void addHeldItem() {
      Minecraft minecraft = Minecraft.getInstance();
      ItemStack held = minecraft.player == null ? ItemStack.EMPTY : minecraft.player.getMainHandItem();
      if (held.isEmpty()) {
         this.feedback(Component.translatable("screen.enchantment-outline.whitelist.empty_hand"), COLOR_ERROR);
      } else {
         String id = OutlineStyle.itemId(held);
         if (this.config.isWhitelisted(id)) {
            this.feedback("already", id, COLOR_ERROR);
         } else {
            this.config.addToWhitelist(id);
            this.rebuildRows();
            this.scroll = Math.max(0, this.rows.size() - VISIBLE_ROWS);
            this.updateSuggestions(this.idBox.getValue());
            this.feedback("added", id, COLOR_SUCCESS);
         }
      }
   }

   private void feedback(String key, String argument, int color) {
      this.feedback(Component.translatable("screen.enchantment-outline.whitelist." + key, new Object[]{argument}), color);
   }

   private void feedback(Component message, int color) {
      this.feedback = message;
      this.feedbackColor = color;
      this.feedbackUntil = System.currentTimeMillis() + FEEDBACK_MS;
   }

   private void clearFocusRing() {
      this.setFocused((GuiEventListener)null);
   }

   private void playClick() {
      Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
   }

   public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
      double mouseX = event.x();
      double mouseY = event.y();
      if (this.overSuggestions(mouseX, mouseY)) {
         this.suggestionIndex = (int)((mouseY - (double)this.suggestionsTop()) / (double)SUGGESTION_HEIGHT);
         this.applySuggestion();
         this.playClick();
         return true;
      } else {
         int left = this.listLeft();

         for(int visible = 0; visible < VISIBLE_ROWS; ++visible) {
            int index = this.scroll + visible;
            if (index >= this.rows.size()) {
               break;
            }

            int top = LIST_TOP + visible * ROW_HEIGHT;
            if (!(mouseY < (double)top) && !(mouseY >= (double)(top + ROW_HEIGHT))) {
               Row row = (Row)this.rows.get(index);
               if (this.inside(mouseX, this.colorX(left), mouseY, top)) {
                  OutlineConfig.WhitelistEntry target = row.entry();
                  if (event.button() == 1) {
                     // 右键：清除自定义颜色，回退到分组调色板。
                     target.colorHex = null;
                     this.config.save();
                     this.playClick();
                  } else {
                     String initial = target.colorHex != null ? target.colorHex : this.defaultColorHex(target);
                     ColorPickerScreen.open(this, initial, (hex) -> {
                        target.colorHex = hex;
                        this.config.save();
                     });
                  }

                  return true;
               }

               if (this.inside(mouseX, this.waiveX(left), mouseY, top)) {
                  row.entry().ignoreEnchantment = !row.entry().ignoreEnchantment;
                  this.playClick();
                  return true;
               }

               if (this.inside(mouseX, this.removeX(left), mouseY, top)) {
                  this.config.removeFromWhitelist(row.entry().id);
                  this.rebuildRows();
                  this.updateSuggestions(this.idBox.getValue());
                  this.playClick();
                  return true;
               }
            }
         }

         return super.mouseClicked(event, doubleClick);
      }
   }

   private boolean inside(double mouseX, int x, double mouseY, int rowTop) {
      int y = rowTop + 1;
      return mouseX >= (double)x && mouseX < (double)(x + ACTION_SIZE) && mouseY >= (double)y && mouseY < (double)(y + ACTION_SIZE);
   }

   /** 行内三个操作按钮，从列表右缘向左排列。 */
   private int removeX(int left) {
      return left + LIST_WIDTH - ACTION_SIZE - 2;
   }

   private int waiveX(int left) {
      return this.removeX(left) - ACTION_SIZE - ACTION_GAP;
   }

   /** 自定义颜色色块，位于豁免按钮左侧（间距一致）。 */
   private int colorX(int left) {
      return this.waiveX(left) - ACTION_SIZE - ACTION_GAP;
   }

   /** 无自定义颜色时的分组调色板颜色：豁免物品用通用色，其余用工具色。 */
   private String defaultColorHex(OutlineConfig.WhitelistEntry entry) {
      return entry.ignoreEnchantment ? this.config.generalColorHex : this.config.colorHex;
   }

   public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
      int max = Math.max(0, this.rows.size() - VISIBLE_ROWS);
      this.scroll = Math.max(0, Math.min(max, this.scroll - (int)Math.signum(deltaY)));
      return true;
   }

   public boolean keyPressed(KeyEvent event) {
      if (this.idBox.isFocused() && !this.suggestions.isEmpty()) {
         switch (event.key()) {
            case 258:
               this.applySuggestion();
               return true;
            case 264:
               this.suggestionIndex = Math.floorMod(this.suggestionIndex + 1, this.suggestions.size());
               return true;
            case 265:
               this.suggestionIndex = Math.floorMod(this.suggestionIndex - 1, this.suggestions.size());
               return true;
         }
      }

      if (!this.idBox.isFocused() || event.key() != 257 && event.key() != 335) {
         return super.keyPressed(event);
      } else {
         this.addTyped();
         return true;
      }
   }

   public void onClose() {
      this.config.save();
      Minecraft.getInstance().setScreenAndShow(this.parent);
   }

   public boolean isPauseScreen() {
      return false;
   }

   public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
      this.extractTransparentBackground(graphics);
      int left = this.listLeft();
      graphics.fill(left, LIST_TOP, left + LIST_WIDTH, this.listBottom(), COLOR_LIST_BG);
      graphics.outline(left, LIST_TOP, LIST_WIDTH, LIST_HEIGHT, COLOR_FRAME);
   }

   public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
      super.extractRenderState(graphics, mouseX, mouseY, partialTick);
      int left = this.listLeft();
      graphics.centeredText(this.font, this.title, this.width / 2, 16, -1);
      if (!this.rows.isEmpty()) {
         int from = this.scroll + 1;
         int to = Math.min(this.rows.size(), this.scroll + VISIBLE_ROWS);
         graphics.centeredText(this.font, Component.literal(from + "-" + to + "/" + this.rows.size()), this.width / 2, 30, COLOR_COUNTER);
      }

      Component hovered = null;

      for(int visible = 0; visible < VISIBLE_ROWS; ++visible) {
         int index = this.scroll + visible;
         if (index >= this.rows.size()) {
            break;
         }

         Row row = (Row)this.rows.get(index);
         int top = LIST_TOP + visible * ROW_HEIGHT;
         boolean overRow = mouseY >= top && mouseY < top + ROW_HEIGHT && mouseX >= left && mouseX < left + LIST_WIDTH && !this.overSuggestions((double)mouseX, (double)mouseY);
         graphics.fill(left + 1, top + 1, left + LIST_WIDTH - 1, top + ROW_HEIGHT - 1, overRow ? COLOR_ROW_HOVER : COLOR_ROW);
         if (row.known()) {
            graphics.item(row.icon(), left + 4, top + 2);
         }

         graphics.text(this.font, row.name(), left + ICON_SIZE + 10, top + 6, row.entry().ignoreEnchantment ? COLOR_NAME_WAIVED : COLOR_NAME, false);
         Component tip = this.drawColorSwatch(graphics, row, this.colorX(left), top, mouseX, mouseY);
         if (tip != null) {
            hovered = tip;
         }

         tip = this.drawWaiveButton(graphics, row, this.waiveX(left), top, mouseX, mouseY);
         if (tip != null) {
            hovered = tip;
         }

         tip = this.drawRemoveButton(graphics, this.removeX(left), top, mouseX, mouseY);
         if (tip != null) {
            hovered = tip;
         }
      }

      if (this.rows.isEmpty()) {
         graphics.centeredText(this.font, Component.translatable("screen.enchantment-outline.whitelist.empty"), this.width / 2, 54, COLOR_ERROR);
      }

      if (System.currentTimeMillis() < this.feedbackUntil) {
         graphics.text(this.font, this.feedback, left, this.feedbackY(), this.feedbackColor, false);
      }

      this.drawSuggestions(graphics, mouseX, mouseY);
      if (hovered != null) {
         graphics.setTooltipForNextFrame(this.font, hovered, mouseX, mouseY);
      }

   }

   private void drawSuggestions(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
      if (!this.suggestions.isEmpty() && this.idBox.isFocused()) {
         int x = this.idBox.getX();
         int top = this.suggestionsTop();
         int boxWidth = this.idBox.getWidth();
         int boxHeight = this.suggestions.size() * SUGGESTION_HEIGHT;
         graphics.fill(x, top, x + boxWidth, top + boxHeight, -15987700);
         graphics.outline(x, top, boxWidth, boxHeight, -7631989);

         for(int i = 0; i < this.suggestions.size(); ++i) {
            int y = top + i * SUGGESTION_HEIGHT;
            boolean hover = mouseX >= x && mouseX < x + boxWidth && mouseY >= y && mouseY < y + SUGGESTION_HEIGHT;
            boolean selected = i == Math.floorMod(this.suggestionIndex, this.suggestions.size());
            if (hover || selected) {
               graphics.fill(x + 1, y, x + boxWidth - 1, y + SUGGESTION_HEIGHT, 1090519039);
            }

            graphics.text(this.font, (String)this.suggestions.get(i), x + 3, y + 2, selected ? -171 : -4473925, false);
         }

      }
   }

   /**
    * 自定义颜色色块：填充条目的实际颜色。白框表示已设自定义色；灰框表示仍跟随分组调色板（通用/工具色）。
    */
   private Component drawColorSwatch(GuiGraphicsExtractor graphics, Row row, int x, int rowTop, int mouseX, int mouseY) {
      int y = rowTop + 1;
      boolean hover = overAction(x, y, mouseX, mouseY);
      boolean hasCustom = row.entry().colorHex != null;
      int rgb = OutlineConfig.parseRgbOrDefault(hasCustom ? row.entry().colorHex : this.defaultColorHex(row.entry()), DEFAULT_COLOR_RGB);
      drawActionPlate(graphics, x, y, hover, COLOR_ACTION_HOVER);
      graphics.fill(x + 3, y + 3, x + 15, y + 15, -16777216 | rgb);
      graphics.outline(x + 3, y + 3, 12, 12, hasCustom ? -1 : COLOR_FRAME);
      return hover ? Component.translatable("screen.enchantment-outline.whitelist.color") : null;
   }

   private Component drawWaiveButton(GuiGraphicsExtractor graphics, Row row, int x, int rowTop, int mouseX, int mouseY) {
      int y = rowTop + 1;
      boolean hover = overAction(x, y, mouseX, mouseY);
      boolean waived = row.entry().ignoreEnchantment;
      drawActionPlate(graphics, x, y, hover, COLOR_ACTION_HOVER);
      graphics.item(new ItemStack(Items.ENCHANTED_BOOK), x + 1, y + 1);
      if (waived) {
         graphics.fill(x + 1, y + 1, x + 1 + ICON_SIZE, y + 1 + ICON_SIZE, -1339019216);
      }

      return hover ? Component.translatable(waived ? "screen.enchantment-outline.whitelist.enchant_waived" : "screen.enchantment-outline.whitelist.enchant_required") : null;
   }

   private Component drawRemoveButton(GuiGraphicsExtractor graphics, int x, int rowTop, int mouseX, int mouseY) {
      int y = rowTop + 1;
      boolean hover = overAction(x, y, mouseX, mouseY);
      drawActionPlate(graphics, x, y, hover, COLOR_ACTION_REMOVE_HOVER);
      graphics.centeredText(this.font, Component.literal("✖"), x + ACTION_SIZE / 2, y + 5, hover ? -32640 : -3355444);
      return hover ? Component.translatable("screen.enchantment-outline.whitelist.remove") : null;
   }

   /** 三个操作按钮共用同一命中区与底板。 */
   private static boolean overAction(int x, int y, int mouseX, int mouseY) {
      return mouseX >= x && mouseX < x + ACTION_SIZE && mouseY >= y && mouseY < y + ACTION_SIZE;
   }

   private static void drawActionPlate(GuiGraphicsExtractor graphics, int x, int y, boolean hover, int hoverColor) {
      graphics.fill(x, y, x + ACTION_SIZE, y + ACTION_SIZE, hover ? hoverColor : COLOR_ACTION_IDLE);
   }

   private record Row(OutlineConfig.WhitelistEntry entry, ItemStack icon, Component name, boolean known) {
   }
}
