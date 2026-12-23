package com.outline.client.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.annotations.SerializedName;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 全部描边功能的用户配置，以 Gson 持久化到 {@code config/enchantment_outline.json}（只依赖字段名）。
 *
 * <p>四个视觉分组——手持武器/工具、穿戴盔甲、通用物品（无视附魔强制描边的白名单条目，如不死图腾）、GUI 物品图标——
 * 各自拥有独立的开关、厚度与颜色。图标没有独立厚度，复用武器/工具的值。
 */
public final class OutlineConfig {
   private static final Logger LOGGER = LoggerFactory.getLogger("EnchantmentOutline/Config");
   private static final Gson GSON = (new GsonBuilder()).setPrettyPrinting().create();
   private static final Path FILE;
   private static final String STYLE_THIN = "thin";
   private static final String STYLE_THICK = "thick";
   private static final String STYLE_LARGE = "large";
   private static final Pattern HEX_PATTERN = Pattern.compile("#[0-9a-fA-F]{6}");
   /** {@link #normalizeHex} 接受的两种裸写法（不带 {@code #}）：预编译，避免每敲一个字符就重新编译一次正则。 */
   private static final Pattern BARE_HEX_6 = Pattern.compile("[0-9a-fA-F]{6}");
   private static final Pattern BARE_HEX_3 = Pattern.compile("[0-9a-fA-F]{3}");
   /**
    * 各组默认主题色：材质包（Enchantment Outlines）轮廓贴图实测值 淡粉白 (255,215,255)，
    * 也是非法/缺失颜色的统一兜底值。旧默认淡紫经 {@link #LEGACY_DEFAULT_COLOR_HEX} 迁移升级。
    */
   public static final String DEFAULT_COLOR_HEX = "#FFD7FF";
   /** 历史默认色（淡紫）：仅用于迁移识别——用户没改过色的旧配置升到新默认，手动选过此色的不动。 */
   public static final String LEGACY_DEFAULT_COLOR_HEX = "#D088FC";
   public static final String RAINBOW_OFF = "off";
   public static final String RAINBOW_GLOBAL = "global";
   private static final String[] DEFAULT_WHITELIST;
   private static final String[] ADDED_SINCE_VERSION_1;
   public static final OutlineConfig INSTANCE;

   /** 原版附魔流光的着色（浅粉，参考 custom-glow 效果），ARGB。 */
   public static final int GLOW_TINT = 0xFFFFD6FF;

   // 武器 / 工具（手持）组。
   public boolean outlineEnabled = true;
   public int outlineThickness = 3;
   public int outlinePercent = 50;
   public String outlineStyle;
   public String colorHex = DEFAULT_COLOR_HEX;
   public String rainbowMode = "off";
   /** 为 false 时工具/武器描边壳不带附魔流光；本体始终不带。 */
   public boolean toolGlint = true;

   // 盔甲（穿戴）组。
   public boolean armorEnabled = true;
   public int armorThickness = 3;
   public int armorPercent = 50;
   public String armorColorHex = DEFAULT_COLOR_HEX;
   public String armorRainbowMode = "off";
   /** 为 false 时盔甲描边壳不带附魔流光；穿戴中的盔甲本体始终不带。 */
   public boolean armorGlint = true;

   // 通用物品组：白名单中无视附魔强制描边的条目（如不死图腾）。
   @SerializedName(value = "generalEnabled", alternate = {"totemEnabled"})
   public boolean generalEnabled = true;
   @SerializedName(value = "generalPercent", alternate = {"totemPercent"})
   public int generalPercent = 50;
   @SerializedName(value = "generalColorHex", alternate = {"totemColorHex"})
   public String generalColorHex = "#FFF3A5";
   @SerializedName(value = "generalRainbowMode", alternate = {"totemRainbowMode"})
   public String generalRainbowMode = "off";

   // GUI 物品图标组：只有开关与颜色，厚度复用武器/工具的值。
   public boolean guiEnabled = true;
   public String guiColorHex = DEFAULT_COLOR_HEX;
   public String guiRainbowMode = "off";

   // 全局共享设置。
   public float rainbowSpeed = 0.5F;
   @SerializedName(value = "generalRainbowSpeed", alternate = {"totemRainbowSpeed"})
   public float generalRainbowSpeed = 0.5F;
   public int configVersion = 0;
   public String displayMode = "all";
   public List<WhitelistEntry> whitelist = defaultWhitelist();
   /**
    * {@code id → 条目} 索引：白名单查询（是否白名单/是否通用条目/单条目自定义色）在<b>每次物品提交</b>都要跑，
    * 而默认列表就有 ~50 条，线性扫纯属浪费。它不是第二份真相：只在 {@link #whitelistEntry} 里按列表尺寸自动重建，
    * 两个变更方法再显作废一次，所以即使将来有别处直接改列表也不会读到过期结果。
    * {@code transient}：Gson 只存 {@link #whitelist}，不能把索引也写进配置文件。
    */
   private transient Map<String, WhitelistEntry> whitelistIndex;
   private transient int whitelistIndexedSize = -1;

   private static List<WhitelistEntry> defaultWhitelist() {
      List<WhitelistEntry> list = new ArrayList<>(DEFAULT_WHITELIST.length + 1);

      for(String id : DEFAULT_WHITELIST) {
         list.add(new WhitelistEntry(id, false));
      }

      list.add(new WhitelistEntry("minecraft:totem_of_undying", true));
      return list;
   }

   private static OutlineConfig load() {
      if (Files.isRegularFile(FILE)) {
         try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
            OutlineConfig loaded = (OutlineConfig)GSON.fromJson(reader, OutlineConfig.class);
            if (loaded != null) {
               loaded.sanitize();
               return loaded;
            }
         } catch (JsonParseException | IOException e) {
            LOGGER.warn("Failed to read {}, falling back to defaults", FILE, e);
         }
      }

      return new OutlineConfig();
   }

   public void save() {
      this.sanitize();

      try {
         Files.createDirectories(FILE.getParent());
         try (Writer writer = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
            GSON.toJson(this, writer);
         }
      } catch (IOException e) {
         LOGGER.warn("Failed to write {}", FILE, e);
      }
   }

   private void sanitize() {
      if (this.outlineThickness == 0) {
         this.outlineThickness = thicknessFromOldStyle(this.outlineStyle);
      }

      this.outlineThickness = Mth.clamp(this.outlineThickness, 1, 5);
      this.armorThickness = Mth.clamp(this.armorThickness, 1, 5);
      this.outlineStyle = null;
      this.rainbowMode = sanitizeRainbowMode(this.rainbowMode);
      this.armorRainbowMode = sanitizeRainbowMode(this.armorRainbowMode);
      this.guiRainbowMode = sanitizeRainbowMode(this.guiRainbowMode);
      this.generalRainbowMode = sanitizeRainbowMode(this.generalRainbowMode);
      if (!(this.rainbowSpeed >= 0.01F) || !(this.rainbowSpeed <= 1.0F)) {
         this.rainbowSpeed = 0.5F;
      }

      this.generalRainbowSpeed = this.rainbowSpeed;
      this.colorHex = sanitizeHex(this.colorHex, DEFAULT_COLOR_HEX);
      this.armorColorHex = sanitizeHex(this.armorColorHex, this.colorHex);
      this.guiColorHex = sanitizeHex(this.guiColorHex, this.colorHex);
      this.generalColorHex = sanitizeHex(this.generalColorHex, "#FFF3A5");
      if (!"all".equals(this.displayMode) && !"self".equals(this.displayMode)) {
         this.displayMode = "all";
      }

      if (this.whitelist == null) {
         this.whitelist = defaultWhitelist();
      } else {
         Map<String, WhitelistEntry> unique = new LinkedHashMap<>();

         for(WhitelistEntry entry : this.whitelist) {
            if (entry != null && entry.id != null && !entry.id.isBlank()) {
               unique.putIfAbsent(entry.id, entry);
            }
         }

         this.whitelist = new ArrayList<>(unique.values());
         if (this.configVersion < 3) {
            for(String id : ADDED_SINCE_VERSION_1) {
               this.addToWhitelist(id);
            }
         }
      }

      // 迁移 v4 之前的配置：盔甲与 GUI 曾经共用武器颜色/档位，拷一份武器值以保持原有观感。
      if (this.configVersion < 4) {
         this.armorThickness = this.outlineThickness;
         this.armorColorHex = this.colorHex;
         this.armorRainbowMode = this.rainbowMode;
         this.guiColorHex = this.colorHex;
         this.guiRainbowMode = this.rainbowMode;
      }

      // 迁移 v5 之前的配置：厚度从 1~5 离散档改为 0~100 连续百分比，按旧档位反推百分比以保持观感。
      // 通用物品百分比经 totemPercent 别名已是百分比，无需反推。
      if (this.configVersion < 5) {
         this.outlinePercent = levelToPercent(this.outlineThickness);
         this.armorPercent = levelToPercent(this.armorThickness);
      }

      this.outlinePercent = Mth.clamp(this.outlinePercent, 0, MAX_THICKNESS_PERCENT);
      this.armorPercent = Mth.clamp(this.armorPercent, 0, MAX_THICKNESS_PERCENT);
      this.generalPercent = Mth.clamp(this.generalPercent, 0, MAX_THICKNESS_PERCENT);
      // 迁移 v6 之前的配置：默认色从淡紫改为材质包实测淡粉白。只升级仍是旧默认值的字段——
      // 用户手动选回淡紫的视为自选色，保持不动（v<4 的拷贝迁移在前，故这里按洗过的值匹配）。
      // 【必须加 configVersion < 6 门控】sanitize() 在 load 与 save 两条路都跑：不加门控的话，
      // 用户在配置界面预设色板选淡紫 #D088FC 后，关闭界面触发的 save() 会把它当成“旧默认残留”
      // 重置成 #FFD7FF 再写盘 → 重新打开配置看到颜色被重置，只能再选一遍（颜色重置 bug）。
      if (this.configVersion < 6) {
         if (LEGACY_DEFAULT_COLOR_HEX.equalsIgnoreCase(this.colorHex)) {
            this.colorHex = DEFAULT_COLOR_HEX;
         }

         if (LEGACY_DEFAULT_COLOR_HEX.equalsIgnoreCase(this.armorColorHex)) {
            this.armorColorHex = DEFAULT_COLOR_HEX;
         }

         if (LEGACY_DEFAULT_COLOR_HEX.equalsIgnoreCase(this.guiColorHex)) {
            this.guiColorHex = DEFAULT_COLOR_HEX;
         }
      }

      // 清掉格式非法的单条目颜色，渲染层只会看到合法 #RRGGBB 或 null（走分组调色板）。
      if (this.whitelist != null) {
         for(WhitelistEntry entry : this.whitelist) {
            if (entry != null && entry.colorHex != null && !isHexColor(entry.colorHex)) {
               entry.colorHex = null;
            }
         }
      }

      this.configVersion = 6;
   }

   /** 是否为合法的 {@code #RRGGBB} 颜色（渲染层唯一接受的格式）。 */
   public static boolean isHexColor(@Nullable String value) {
      return value != null && HEX_PATTERN.matcher(value).matches();
   }

   public static String sanitizeHex(String value, String fallback) {
      return isHexColor(value) ? value : fallback;
   }

   /**
    * 把粘贴/输入的文本规范成大写 {@code #RRGGBB}：接受裸 {@code RRGGBB}、{@code 0x} 前缀和缩写 {@code #RGB}，
    * 其余一律返回 {@code null}。
    */
   @Nullable
   public static String normalizeHex(@Nullable String raw) {
      if (raw == null) {
         return null;
      }

      String s = raw.trim();
      if (s.startsWith("#")) {
         s = s.substring(1);
      } else if (s.regionMatches(true, 0, "0x", 0, 2)) {
         s = s.substring(2);
      }

      if (BARE_HEX_6.matcher(s).matches()) {
         return "#" + s.toUpperCase(Locale.ROOT);
      }

      if (!BARE_HEX_3.matcher(s).matches()) {
         return null;
      }

      StringBuilder expanded = new StringBuilder(7).append('#');

      for (char c : s.toCharArray()) {
         expanded.append(c).append(c);
      }

      return expanded.toString().toUpperCase(Locale.ROOT);
   }

   /**
    * 白名单里该 id 的条目，不在则 {@code null}。四个公开查询都走这一句，所以“同一条目被扫四遍”也不会再发生。
    *
    * <p>索引只在列表尺寸变化时重建（默认列表几十条，重建成本微乎其微）；重复 id / 空条目在建树时被丢弃，
    * 语义与原来的“取第一条命中”一致。
    */
   @Nullable
   private WhitelistEntry whitelistEntry(@Nullable String itemId) {
      List<WhitelistEntry> list = this.whitelist;
      if (itemId == null || list == null) {
         return null;
      }

      Map<String, WhitelistEntry> index = this.whitelistIndex;
      if (index == null || this.whitelistIndexedSize != list.size()) {
         index = new HashMap<>(Math.max(16, list.size() * 2));

         for (WhitelistEntry entry : list) {
            if (entry != null && entry.id != null) {
               index.putIfAbsent(entry.id, entry);
            }
         }

         this.whitelistIndex = index;
         this.whitelistIndexedSize = list.size();
      }

      return index.get(itemId);
   }

   public boolean whitelistAllows(String itemId, boolean enchanted) {
      WhitelistEntry entry = this.whitelistEntry(itemId);
      return entry != null && (enchanted || entry.ignoreEnchantment);
   }

   public boolean isWhitelisted(String itemId) {
      return this.whitelistEntry(itemId) != null;
   }

   /** 白名单条目自定义的描边颜色；返回 {@code null} 表示回退到分组调色板（通用/工具色）。 */
   @Nullable
   public String whitelistColorHex(String itemId) {
      WhitelistEntry entry = this.whitelistEntry(itemId);
      return entry == null ? null : entry.colorHex;
   }

   /** 是否为无视附魔强制描边的白名单条目（通用物品，如不死图腾）。 */
   public boolean isGeneralItem(String itemId) {
      WhitelistEntry entry = this.whitelistEntry(itemId);
      return entry != null && entry.ignoreEnchantment;
   }

   public void addToWhitelist(String itemId) {
      if (!this.isWhitelisted(itemId)) {
         this.whitelist.add(new WhitelistEntry(itemId, false));
         // 尺寸凑巧不变（一次删除 + 一次新增）也不能读到旧索引，显式作废。
         this.whitelistIndexedSize = -1;
      }

   }

   public void removeFromWhitelist(String itemId) {
      this.whitelist.removeIf((entry) -> entry == null || itemId.equals(entry.id));
      this.whitelistIndexedSize = -1;
   }

   private static int thicknessFromOldStyle(String style) {
      if (STYLE_THIN.equals(style)) {
         return 1;
      } else if (!STYLE_THICK.equals(style) && !"fine".equals(style)) {
         return STYLE_LARGE.equals(style) ? 5 : 3;
      } else {
         return 3;
      }
   }

   private static String sanitizeRainbowMode(String mode) {
      if (!RAINBOW_OFF.equals(mode) && !RAINBOW_GLOBAL.equals(mode)) {
         return "vertical".equals(mode) ? RAINBOW_GLOBAL : RAINBOW_OFF;
      } else {
         return mode;
      }
   }

   /** 0%（最细）与 100%（最粗）对应的厚度，对齐历史的 1 档与 5 档像素。 */
   private static final float MIN_THICKNESS_PX = 0.17678F;
   private static final float MAX_THICKNESS_PX = 0.70711F;

   /**
    * 滑杆上限。100% 对应 {@link #MAX_THICKNESS_PX}（历史 5 档观感），100%~200% 按同一斜率继续增长，约可达两倍。
    */
   public static final int MAX_THICKNESS_PERCENT = 200;

   /** 连续厚度百分比（0~{@link #MAX_THICKNESS_PERCENT}）线性映射为渲染层使用的像素厚度。 */
   private static float percentToPixels(int percent) {
      int p = Mth.clamp(percent, 0, MAX_THICKNESS_PERCENT);
      return MIN_THICKNESS_PX + (MAX_THICKNESS_PX - MIN_THICKNESS_PX) * (float)p / 100.0F;
   }

   /** 遗留辅助：把旧的离散 1~5 档换算成百分比（0/25/50/75/100）。 */
   private static int levelToPercent(int level) {
      return Mth.clamp((Mth.clamp(level, 1, 5) - 1) * 25, 0, 100);
   }

   public float thicknessPixels() {
      return percentToPixels(this.outlinePercent);
   }

   public float armorThicknessPixels() {
      return percentToPixels(this.armorPercent);
   }

   public float generalThicknessPixels() {
      return percentToPixels(this.generalPercent);
   }

   /** GUI 图标描边厚度固定，不受工具/厚度滑杆控制。 */
   public static final int GUI_THICKNESS_PERCENT = 50;

   public float guiThicknessPixels() {
      return percentToPixels(GUI_THICKNESS_PERCENT);
   }

   public int colorRgb() {
      return parseRgb(this.colorHex);
   }

   public int armorColorRgb() {
      return parseRgb(this.armorColorHex);
   }

   public int generalColorRgb() {
      return parseRgb(this.generalColorHex);
   }

   public int guiColorRgb() {
      return parseRgb(this.guiColorHex);
   }

   /**
    * {@code #RRGGBB} → 0xRRGGBB。颜色在<b>每次描边提交</b>里都要读（手持/GUI 通道每帧几十次），而配置里的字符串
    * 就固定那几个值，故按串缓存，省掉每次的 {@code substring} + {@code parseInt}。
    * 调用方传入的都是 {@link #sanitize()} 洗过的合法值，非法串在此不会出现在渲染路径上。
    */
   private static final Map<String, Integer> RGB_CACHE = new ConcurrentHashMap<>();

   public static int parseRgb(String hex) {
      return RGB_CACHE.computeIfAbsent(hex, (value) -> Integer.parseInt(value.substring(1), 16));
   }

   /** 解析 {@code #RRGGBB}；缺失或格式错误时用 {@code fallback}。 */
   public static int parseRgbOrDefault(@Nullable String hex, int fallback) {
      return isHexColor(hex) ? parseRgb(hex) : fallback;
   }

   static {
      FILE = Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("enchantment_outline.json");
      DEFAULT_WHITELIST = new String[]{"minecraft:wooden_sword", "minecraft:stone_sword", "minecraft:copper_sword", "minecraft:iron_sword", "minecraft:golden_sword", "minecraft:diamond_sword", "minecraft:netherite_sword", "minecraft:wooden_pickaxe", "minecraft:stone_pickaxe", "minecraft:copper_pickaxe", "minecraft:iron_pickaxe", "minecraft:golden_pickaxe", "minecraft:diamond_pickaxe", "minecraft:netherite_pickaxe", "minecraft:wooden_axe", "minecraft:stone_axe", "minecraft:copper_axe", "minecraft:iron_axe", "minecraft:golden_axe", "minecraft:diamond_axe", "minecraft:netherite_axe", "minecraft:wooden_shovel", "minecraft:stone_shovel", "minecraft:copper_shovel", "minecraft:iron_shovel", "minecraft:golden_shovel", "minecraft:diamond_shovel", "minecraft:netherite_shovel", "minecraft:wooden_hoe", "minecraft:stone_hoe", "minecraft:copper_hoe", "minecraft:iron_hoe", "minecraft:golden_hoe", "minecraft:diamond_hoe", "minecraft:netherite_hoe", "minecraft:wooden_spear", "minecraft:stone_spear", "minecraft:copper_spear", "minecraft:iron_spear", "minecraft:golden_spear", "minecraft:diamond_spear", "minecraft:netherite_spear", "minecraft:bow", "minecraft:crossbow", "minecraft:trident", "minecraft:mace", "minecraft:shield", "minecraft:fishing_rod", "minecraft:shears"};
      ADDED_SINCE_VERSION_1 = new String[]{"minecraft:wooden_spear", "minecraft:stone_spear", "minecraft:copper_spear", "minecraft:iron_spear", "minecraft:golden_spear", "minecraft:diamond_spear", "minecraft:netherite_spear", "minecraft:copper_sword", "minecraft:copper_pickaxe", "minecraft:copper_axe", "minecraft:copper_shovel", "minecraft:copper_hoe"};
      INSTANCE = load();
   }

   public static final class WhitelistEntry {
      public String id;
      public boolean ignoreEnchantment;
      /** 该物品的自定义描边颜色；{@code null} 表示用分组调色板。可为空，旧配置照常加载。 */
      @Nullable
      public String colorHex;

      public WhitelistEntry() {
      }

      public WhitelistEntry(String id, boolean ignoreEnchantment) {
         this.id = id;
         this.ignoreEnchantment = ignoreEnchantment;
      }
   }
}
