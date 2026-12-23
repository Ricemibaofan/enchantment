# Photon 光影（v1.4 附魔轮廓改造版）优化点全解

> 对象：`photon_v1.4.zip`（基于 Photon v1.4，为配合 `com.outline` 附魔轮廓模组而做的**光影侧**改造）。
> 源码工作树：`photon_work/shaders/`；部署脚本：`repack_photon.ps1`（把 work 树里清单内的文件覆盖进游戏 `shaderpacks` 的 zip 并镜像到 `shader/`）。
> 技术栈：Iris + Sodium，MC 26.2。
>
> 本文只收录**光影包（GLSL / shaders.properties）层面**的优化点；模组 Java 侧（Mixin、几何生成、收集器排序等）见 `BUGS.md`。
> 每条按 **现象/目的 → 原理/根因 → 修改代码 → 解释/注意** 组织。代码片段均摘自当前实际部署的文件。

---

## 目录

1. [附魔流光遮挡复核（occlusionfix 的核心）](#1-附魔流光遮挡复核glint_depth_recheck)
2. [colortex1 声明守卫取并集（未装 DH 时编译失败）](#2-colortex1-声明守卫取并集)
3. [薄壳辉光外溢：保色相的纯亮度抬升](#3-薄壳辉光外溢thin_shell_glow_spill保色相纯亮度抬升)
4. [描边"不写深度"策略（不可能三角的一角）](#4-描边不写深度策略)
5. [天空段描边复用地形同一套着色函数](#5-天空段描边复用地形同一套着色函数)
6. [天空描边成员判定：colortex1 全通道](#6-天空描边成员判定colortex1-全通道)
7. [禁止邻域膨胀借用判据](#7-禁止邻域膨胀借用)
8. [【本次】保色相亮度下限 OUTLINE_SKY_MIN_LUMA](#8-本次优化保色相亮度下限-outline_sky_min_luma)
9. [部署机制与 work 树漂移地雷](#9-部署机制与-work-树漂移地雷)
10. [深度记号的悬垂像素回落成真空天空（链前两格环贴天空的黑边）](#10-深度记号的悬垂像素回落成真空天空第一人称环贴天空那圈黑边)
11. [第三人称手持描边搬到链前（光影侧只需放宽一条判据）](#11-第三人称手持描边搬到链前)

---

## 1. 附魔流光遮挡复核（GLINT_DEPTH_RECHECK）

### 现象 / 目的
非附魔的盔甲 / 实体挡不住附魔物品的流光：流光像贴在屏幕上，穿透了本应在它前面的实体。典型场景——玩家盔甲背后展示框里的附魔物品，其流光会盖到玩家盔甲上。

### 原理 / 根因
Photon 把附魔流光（`gbuffers_armor_glint`）以 **`ONE ONE` 加法混合**写进半透明层 `colortex13`。加法累加意味着"写进去就和深度脱钩"：后画的前景实体**擦不掉**先前那笔背景流光。合成阶段 `c1_blend_layers.fsh` 只是把 `colortex13` 直接叠到画面上，缺少"这一笔流光到底在不在当前前表面后面"的深度复核。

解法思路：让 glint pass **额外**把"本像素最近一笔（=离眼睛最近那笔）流光"记录到一张独立的、覆盖写的缓冲 `colortex16`；合成阶段拿到最终前表面深度后复核，只保留确实落在当前前表面上的那一笔。

### 修改代码

**(a) `program/gbuffers_armor_glint.fsh`** —— 增设 location 1 输出流光记录，并声明 `colortex16` 的格式 / 清零（注意格式 const 必须放在 `/* */` 块注释里，Iris 靠文本扫描读取）：

```glsl
layout(location = 0) out vec4 frag_color;

/*
const int colortex16Format = RGBA16;
const bool colortex16Clear = true;
const vec4 colortex16ClearColor = vec4(0.0, 0.0, 0.0, 0.0);
*/

#if MC_VERSION >= 260100 && !defined VOXY
layout(location = 1) out vec4 glint_record;
/* RENDERTARGETS: 13,16 */
#elif MC_VERSION >= 260100
/* RENDERTARGETS: 13 */
#else
/* RENDERTARGETS: 3 */
#endif
```

main 里的写入（手部笔永远在最前，不走记录；且**绝不能 discard**）：

```glsl
#if MC_VERSION >= 260100 && !defined VOXY
    glint_record = vec4(0.0);
    if (gl_FragCoord.z >= hand_depth) {
        // 颜色照旧进 colortex13；同时向 colortex16 写"本像素最后一笔"的记录：颜色÷4 + 窗口深度。
        // 存 1-z 而非 z：窗口深度贴近 1，half float 在该区间绝对精度约 5e-4，
        // 直接比 z 会把远处流光误判成"更远"；换成 1-z 后近处数值很小，精度足够。
        glint_record = vec4(
            frag_color.rgb * 0.25,
            clamp(1.0 - gl_FragCoord.z, 0.0, 1.0)
        );
    }
#endif
```

**(b) `shaders.properties`** —— `colortex13` 是加法混合，`colortex16` 必须显式配成**覆盖写**：

```properties
# colortex16 = glint record (rgb = color/4, a = 1 - window depth): full replace, written as-is
blend.gbuffers_armor_glint.colortex16 = ONE ZERO ONE ZERO
```

**(c) `include/misc/glint_occlusion.glsl`** —— 把遮挡判据泛化成"绝对项 + 比例项"容差：

```glsl
// front_1mz 必须是 max(1.0 - front_depth, 1e-6) 后的值（调用方保证）。
bool glint_is_occluded(vec4 glint_record, float front_1mz) {
    float tol =
        max(GLINT_OCCLUSION_ABS_TOL, GLINT_OCCLUSION_TOLERANCE * front_1mz);
    return glint_record.a < front_1mz - tol;
}
```

**(d) `program/c1_blend_layers.fsh`** —— 合成阶段复核并替换：

```glsl
#ifdef GLINT_DEPTH_RECHECK
#if MC_VERSION >= 260100 && !defined VOXY
    if (!front_is_hand && translucent_color.a <= 0.0) {
        vec4 glint = texelFetch(colortex16, texel, 0);
        if (glint.a > 0.0) { // a>0 才表示这一像素真被 glint pass 写过（缓冲逐帧清零）
            float front_1mz = max(1.0 - front_depth, 1e-6);
            bool occluded = glint_is_occluded(glint, front_1mz);
            translucent_color.rgb = occluded ? vec3(0.0) : glint.rgb * 4.0;
        }
    }
#endif
#endif
```

### 解释 / 注意
- **默认参数逐像素等价于原实现**：`GLINT_OCCLUSION_TOLERANCE = 0.10`、`GLINT_OCCLUSION_ABS_TOL = 0.0` 时判据退化为 `glint.a < front_1mz*0.90`（原固定 10% 比例容差）。可按硬件分别调绝对下限（近相机稳健）或比例项（远处稳健）。
- **只在 `translucent_color.a <= 0.0`（该像素没有水 / 雨等半透层，rgb 就纯粹是流光）时才替换**；记录缺失（`glint.a == 0`）保持原样，宁可漏光也不误抹流光。
- **已否决**：① 给复核加 `translucent_color.a < 0.02` 的 **alpha 判据**想保护本体 → 反而把**实体也改透**（更糟），必须去掉；② 用 **discard** 清泄漏 → 误杀共用同一 GLINT 程序的模组盔甲 shell / 描边。
- **关键事实**：物品 / 实体 / 盔甲 shell 的流光**全走 `gbuffers_armor_glint`**（Iris 只有 `ProgramId.ArmorGlint`，不存在 `gbuffers_glint`），任何按 alpha / discard 的粗判据都会波及共用同一程序的实体。

---

## 2. colortex1 声明守卫取并集

### 现象 / 目的
装了 occlusionfix 包、**未装 Distant Horizons** 时光影编译失败：
`composite1.fsh: error C1503: undefined variable "colortex1"`（composite1 即 `#include` 的 `c1_blend_layers.fsh`）。装了 DH 则不复现。

### 原理 / 根因
历史上 `colortex1` 只作远景水 gbuffer，其 `uniform sampler2D colortex1;` 声明被 **`#ifdef DISTANT_HORIZONS` 独占**。而遮挡复核补丁在 `#if MC_VERSION >= 260100 && !defined VOXY` 块内**无条件** `texelFetch(colortex1, ...)`（用描边壳 `packedLight=15728880` → colortex1 光照双通道≈(1,1) 作 front_is_outline 标记）。**声明守卫与实际使用守卫不一致**：没装 DH 时声明被预处理器编掉、使用点仍引用 → C1503。

### 修改代码（`program/c1_blend_layers.fsh`）

```glsl
// [Enchantment Outline] 除 Distant Horizons 外，附魔流光遮挡复核也要读 colortex1（描边光照标记判据），
// 其使用条件见下方 MC_VERSION>=260100 && !VOXY 块，故此处取两者并集声明，避免未装 DH 时 C1503 未定义。
#if defined DISTANT_HORIZONS || (MC_VERSION >= 260100 && !defined VOXY)
uniform sampler2D colortex1; // distant water gbuffer / 描边光照标记
#endif
```

### 解释 / 注意
- 通则：**新读某张缓冲时，其声明守卫必须与实际使用守卫取并集**（声明条件 ⊇ 使用条件），不能沿用另一功能（此处 DH）的独占声明。
- 这类"只在特定 mod 组合下复现"的编译错，先按报错变量名找它的 `#ifdef` 声明块，再比对引用点守卫是否被声明覆盖。

---

## 3. 薄壳辉光外溢（THIN_SHELL_GLOW_SPILL）：保色相纯亮度抬升

### 现象 / 目的
材质包给物品画的发光壳在屏幕上只占 1~3 像素，贴图空间模糊无衰减；需要在合成阶段做屏幕空间辉光外溢。但早期实现把浅色 / 白色皮肤**染成一层蓝膜**（正面贴着药水壳的皮肤整片偏蓝）。

### 原理 / 根因
任何形式的"朝壳色混合"都会把壳的色相涂到背景上。最隐蔽的是逐通道 `max(mix(bg, glow, t), bg)`：白色皮肤三通道本来几乎相等，壳色若是饱和蓝，混合后蓝通道升、红绿降，`max()` 只把降的两通道夹回原值、升的蓝通道原样保留 → 净效果"只涨蓝"。

### 修改代码（`program/c1_blend_layers.fsh`，核心合成部分）

```glsl
    // 纯亮度抬升：lift 是允许的亮度增益比例，最多把背景抬到壳自身的亮度。
    // 关键是不允许任何通道单独被推动 —— 只按整体亮度缩放，色相才能保持不变。
    float bg_lum = max(dot(fragment_color, luminance_weights_rec2020), 1e-4);
    float glow_lum = dot(glow, luminance_weights_rec2020);
    float lift = veil * max0(glow_lum - bg_lum) * rcp(bg_lum);

    vec3 lifted = fragment_color * (1.0 + lift);

    // 写进半透层时预乘，并乘 (1 - 已有 alpha) 让辉光排在壳/水层之下合成。
    translucent_color.rgb +=
        (lifted - fragment_color) * (1.0 - translucent_color.a);
```

### 解释 / 注意
- **与第 8 条同一套哲学**：亮度补偿一律用 **rec2020 权重的纯等比缩放**，绝不逐通道混合 / `max`，否则串色。这是本项目处理"提亮但不改色相"的标准手法。
- 已经比壳亮的像素（阳光下浅色表面）`lift` 增益为 0，既不会被推进 tonemap 肩部失色，也不会被染色。
- 另含性能优化：先用 4 向 × 2 半径的**预检**（8 次采样）探邻域有无薄壳，绝大多数像素直接跳过 24 次完整采样。

---

## 4. 描边"不写深度"策略

### 现象 / 目的
穿戴附魔盔甲的描边环在光影下要正确显示，同时不引入黑边 / 闪烁。

### 原理 / 根因
描边层是**不透明 cutout**。写深度会引发连锁问题：
- 紧随其后的"本体重画抠环"用 `LESS_OR_EQUAL` 深度测试，只要描边壳深度先写入，本体重画就输给壳 → **整片填实**；
- 悬在天空中的那圈薄壳背后无实体面，若写真实深度会掉进 d4 **地形分支**吃真实日光自阴影（玩家自身遮挡该空气点阳光）→ **外圈压黑**。

而 Photon 这类 deferred 光影靠"深度是否为空（`depth==1.0`）"判定天空，于是会把大气 / 云颜色直接盖在这圈"无深度"的描边像素上（见第 5 条）。

### 决策
**描边不写深度**（保持干净、无黑边、抠环正常），代价是那圈像素落进 d4 天空分支——由第 5、6、8 条在天空分支里把它"重建"回与地形段一致的着色。

### 解释 / 注意
- 这是"不写深度（干净但淡）↔ 写深度（扎实但黑边）↔ 加亮（撞 ACES 白点串色）"**不可能三角**里选定的一角。
- 已否决：任何"只写深度的天空预留 / 补层"候选（复用未钉平壳、沿视线内沉、单沿法线推、提到描边前）全部实测失败；写深度的辅助几何要么与颜色层足迹完全相同、要么就别写深度。

---

## 5. 天空段描边复用地形同一套着色函数

### 现象 / 目的
贴纯天空那圈描边比贴地形那圈明显偏淡——同一条描边"贴地面发白、贴天空偏深"，两段分叉。

### 原理 / 根因
不写深度的描边落进 d4 天空分支（`depth == 1.0`）。默认天空分支是**合成大气 / 云**，而地形分支还叠加了雾、AO、阴影、云影等一整套处理，两者对同一条描边逐分量不一致。

### 修改代码（`program/d4_deferred_shading.fsh`，天空分支 `#ifdef ENCHANTMENT_OUTLINE` 内）

识别到描边像素后**不合成天空 / 大气**，而是走与地形分支**完全相同**的着色函数，只把 `shadows/ao/cloud_shadows` 强制 = 1（描边壳在最外层、不该被遮挡）：

```glsl
        if (isOutlinePixel) {
            // ...decode_gbuffer_data 解出 oAlbedo/oMaterialMask/oNormal/oLightLevels...
            oNormal = faceforward(oNormal, direction_world, oNormal);
            Material oMaterial = material_from(
                oAlbedo, oMaterialMask, vec3(0.0), oNormal, oLightLevels
            );

            float oNoL = dot(oNormal, light_dir);
            float oNoV = clamp01(dot(oNormal, -direction_world));
            float oLoV = dot(light_dir, -direction_world);
            float oHalfwayNorm = inversesqrt(2.0 * oLoV + 2.0);
            float oNoH = (oNoL + oNoV) * oHalfwayNorm;
            float oLoH = oLoV * oHalfwayNorm + oHalfwayNorm;

            fragment_color = get_diffuse_lighting(
                oMaterial, vec3(0.0), oNormal, oNormal, oNormal, vec3(1.0),
                oLightLevels,
                1.0,   // shadows 强制满（不写深度 → 不吃阴影图）
                0.0,   // 跳过基于 far 平面位置的雾
                0.0,
#ifdef CLOUD_SHADOWS
                1.0,   // cloud_shadows 满
#endif
                1.0,   // ao 满
                oNoL, oNoV, oNoH, oLoV
            );

#if defined WORLD_OVERWORLD || defined WORLD_END
            fragment_color +=
                get_specular_highlight(oMaterial, oNoL, oNoV, oNoH, oLoV, oLoH) *
                light_color * vec3(1.0);
#endif
            fragment_color = purkinje_shift(fragment_color, oLightLevels);
            // ...（亮度下限见第 8 条）...
            return;
        }
```

### 解释 / 注意
- 逐项对齐（含 **specular**，此前天空段唯一缺的着色项就是它）后，"描边贴天空"与"贴地形"逐分量一致 → 消除天空段相对变淡。
- `scene_pos` 传 `vec3(0)`：`COLORED_LIGHTS / HANDHELD_LIGHTING` 均关闭时不参与计算。
- 残余项：SSR（`ENVIRONMENT_REFLECTIONS`）依赖深度，不写深度拿不到，是唯一补不齐的一项（仅 high/ultra 开）。

---

## 6. 天空描边成员判定：colortex1 全通道

### 现象 / 目的
描边在天空背景下出现缺口 / 断续闪烁，且随视角变化。

### 原理 / 根因
判"这个天空像素是不是描边"依赖 `colortex1`（每帧清零，真空天空为 `vec4(0)`）。旧代码只看 `.z`（打包法线），而描边薄条退化法线在某些朝向会让 `.z` 偏小 → 漏判 → 缺口，且随视角法线变化反复越过阈值 = 闪烁。

### 修改代码（`program/d4_deferred_shading.fsh`）

```glsl
        // 描边成员判据必须覆盖 colortex1 全通道：真空天空被每帧清零(vec4(0))，只要任一通道非零就是描边写过。
        bool isOutlinePixel = max(max(gbuffer_data_0.x, gbuffer_data_0.y),
                                  max(gbuffer_data_0.z, gbuffer_data_0.w)) >= 1e-4;
```

### 解释 / 注意
- 前提是 `colortex1` 每帧清零，靠 `gbuffers_all_solid.fsh` 注释块里的 `const bool colortex1Clear = true;`（`buffers.glsl` 里的同名声明对 gbuffer 目标不生效）。

---

## 7. 禁止邻域膨胀借用

### 原则
描边成员判定**只看中心像素**，绝不可做邻域膨胀借用。

### 原因
地形 / 方块像素的法线同样非零，一旦膨胀就会把"天空贴任何几何体的边界"（地平线、方块棱）都误判成描边、按描边着色 → **沿地平线与方块边缘画出一圈白线**（实测已复现并回退）。

---

## 8. 【本次优化】保色相亮度下限 OUTLINE_SKY_MIN_LUMA

### 现象
即便做了第 5 条的逐项对齐，描边在**某些视角**（尤其平视地平线附近）仍会集体变虚 / 变淡。背景是不是天空无关，只是贴亮天空那段最看得出来。

### 原理 / 根因
描边几何由 `gbuffers_basic` 绘制，而 **`gbuffers_basic.fsh` 把写进 gbuffer 的法线写死成常量**：

```glsl
const vec3 normal = vec3(0.0, 1.0, 0.0);
```

于是第 5 条里的 `oNoV = dot(oNormal, -direction_world)` 只随视线变化：**一平视地平线 `oNoV → 0`，GGX specular 整项塌掉**，描边只剩漫反射亮度 → 某个仰俯角区间集体变淡。

### 修改代码（`program/d4_deferred_shading.fsh`）

**(a) 文件级常量**（放在 `void main()` 之前，`#ifndef` 保护，**不依赖 settings.glsl**，原因见第 9 条）：

```glsl
// [Enchantment Outline] 描边贴天空那段的保色相亮度下限。就地定义而不依赖
// settings.glsl：重打包只覆盖清单内的少量文件，pack 内长期存在一批不在清单里的旧着色器，覆盖
// settings.glsl 会让它们失去 define 直接编译失败、Iris 整个关掉光影。想调粗细改这里即可。
#ifndef OUTLINE_SKY_MIN_LUMA
#define OUTLINE_SKY_MIN_LUMA 1.2
#endif
```

**(b) 天空描边分支 `return` 之前**，对已算好的 `fragment_color` 做纯等比亮度下限：

```glsl
            fragment_color = purkinje_shift(fragment_color, oLightLevels);

            // [Enchantment Outline] 保色相亮度下限：gbuffers_basic 把描边法线写死为 (0,1,0)，
            // 平视地平线时 NoV→0、specular 整项塌掉，描边只剩漫反射 → 某些视角变虚。这里做纯
            // 等比缩放把亮度抬到下限，色相与饱和度分量完全保留，且够不到 ACES 白点所以不会发白。
            // 只作用于天空分支这段；贴地形那段在 terrain 分支单独处理，不受影响。
            float oLuma = dot(fragment_color, vec3(0.2623, 0.6780, 0.0595));
            if (oLuma > 1e-5 && oLuma < OUTLINE_SKY_MIN_LUMA) {
                fragment_color *= OUTLINE_SKY_MIN_LUMA / oLuma;
            }
            return;
```

### 解释 / 注意
- **rec2020 亮度权重** `(0.2623, 0.6780, 0.0595)`，与第 3 条同源：**纯缩放、保色相**，不会串色，也够不到 ACES 白点（"加亮去饱和变白"那条路已否决）。
- **只加在天空分支的这段**；贴地形那段不吃此下限，否则会把贴地面一起抬亮，反而重新造成两段分叉。
- `1.2` 是可调旋钮（线性 HDR、下游过 ACES）；嫌淡调大、嫌亮调小。
- 若仍嫌"贴最亮雾白天空对比不够"，那是**色相对比**问题（淡紫 vs 亮白），唯一稳的杠杆是**提高描边饱和度**，而非继续加亮度 / 写深度 / 上 mask。

---

## 9. 部署机制与 work 树漂移地雷

这一节不是渲染优化，而是**保证上面所有优化能安全落地**的机制与血泪教训。

### 9.1 部署流程（`repack_photon.ps1`）
- 游戏运行时该 zip 被**独占锁定**，重打包前必须先关客户端（脚本开头用独占 `File.Open` 试探，锁着就 `LOCKED` 退出、不改任何东西）。
- 用 `ZipArchive(Update)` 手动 `CreateEntry`，条目名用 `/`（`Compress-Archive` 会写反斜杠，Java zip 读取器不认）。
- 覆盖前做时间戳备份，仅保留最近 3 份。
- 部署后镜像一份到项目 `shader/`，两处保持一致。

### 9.2 `settings.glsl` 地雷
**禁止把 work 版 `settings.glsl` 部署进 zip。** pack 里长期存在一批**不在重打包清单内的旧文件**（`gbuffers_hand.fsh`、`include/misc/hand_translucency.glsl`、`glint_occlusion.glsl` 等），它们仍依赖旧 settings 的 define。用 work 版覆盖 settings 会让这些孤儿文件失去 define → `undefined variable HAND_TRANSLUCENT_THRESHOLD` → **整条管线编译失败、Iris 直接关掉光影**。
> 因此新增常量（如 `OUTLINE_SKY_MIN_LUMA`）一律**就地写在消费它的着色器里并用 `#ifndef` 保护**，不要往 settings.glsl 加。

### 9.3 work 树漂移（本次玩家皮肤发白的真因）
- **症状**：部署天空修复后，玩家皮肤整体发白、掉饱和。
- **根因**：`repack` 把 work 树里 `d4 / atrans / basic / c1 / props` 这 5 个文件覆盖进了 zip，但 **work 树对这些文件其实是落后的**——`shaders.properties` 里 work 版比部署包**少了一整批功能选项**（`HAND_TRANSLUCENT_THRESHOLD`、`GLOW_SPILL_INTENSITY`、`PARTICLE_CLASSIFY_CR`、`GLINT_DEPTH_RECHECK`、`ENCHANTMENT_OUTLINE` 等）。覆盖等于把整包功能回退，玩家发白只是最扎眼的症状。（`asolid / aglint / buffers` 恰好两边一致，未受影响。）
- **修复**：从排查崩溃时导出的**好版字节**还原这 5 个文件，再把天空下限（第 8 条）干净地嫁接到好版 d4 基线上。
- **教训**：
  1. `repack` 的前提是"work 树 = 部署包的权威最新源"。一旦两者分叉（有人直接改了 zip、或 work 树落后于某个已发布补丁），repack 会**静默回退**功能。
  2. 改光影前后要做**逐文件比对**（当前部署 zip 内文件 vs work 树），确认方向（是 work 领先还是 zip 领先）再覆盖。
  3. 保留好版快照（如排查时导出的 `z_*.glsl`）是回滚的救命稻草。
  4. 验证以**日志**为准：`ShaderCompileException` / `disabling shaders` / `error C1xxx` 命中数应为 0，且 `Creating pipeline` 出现；最终颜色 / 描边效果由用户进世界目视确认。

---

## 10. 深度记号的悬垂像素回落成真空天空（链前两格环贴天空那圈黑边）

### 现象
开光影、手持附魔物品，描边背景是天空时外沿贴着一圈黑边；背景是地形的段正常，关光影正常。伴随 Java 侧「深度记号层」（`HandDepthMark`，为修展示框重叠啃手环而加）上线出现。原先只出现在第一人称，第 11 条把第三人称手持也搬进链前之后，同一格症状会搬到两个视角上。

### 原理 / 根因
记号层与彩色环不是同一次光栅化：记号走 vanilla `core/position_color`，**不带**光影包在 `gbuffers_basic.vsh` 里给彩色环加的 TAA 逐帧亚像素抖动 → 两趟覆盖面差 ≤1px（TAAU 下按 gbuffer texel 量化，可到 2~3 屏幕像素）。多出来那条像素**有深度**（第一人称是手的压缩深度 `depth < hand_depth`，第三人称手持则是世界深度）**却没有 gbuffer 数据**（`colortex1` 每帧清零 `vec4(0)`），于是 `depth != 1.0` 把它送进 d4 **地形分支**，按「未知表面」（albedo=0、法线退化）做延迟着色 → 黑，再经 TAA 时域平均成稳定黑边。

### 修改代码（`program/d4_deferred_shading.fsh`）

先把第 6 条的真空判据抽成一个函数（原来只内联在天空分支里，现在两处要用）：

```glsl
#ifdef ENCHANTMENT_OUTLINE
bool enchantment_outline_has_gbuffer(vec4 gbuffer_data_0) {
    return max(max(gbuffer_data_0.x, gbuffer_data_0.y),
               max(gbuffer_data_0.z, gbuffer_data_0.w)) >= 1e-4;
}
#endif
```

然后在 `main()` 里紧跟 `fix_hand_depth(depth_mc, is_hand);` 之后、**一切空间换算之前**复位深度：

```glsl
#ifdef ENCHANTMENT_OUTLINE
    if (depth < 1.0 && !enchantment_outline_has_gbuffer(gbuffer_data_0)) {
        depth = 1.0;
    }
#endif
```

### 解释 / 注意
- **必须紧跟在 `fix_hand_depth` 之后**：`is_hand` 是它算出来的，而且它的签名是 `inout float depth`，会把 Iris 手部压进
  [0.3125, 0.5625] 的那段深度就地还原成常规窗口深度——复位排在它前面会被它再改写一次，而且那时也拿不到 `is_hand`。
- **必须复位在空间换算之前**：`atmosphere_scattering` 的 `use_klein_nishina_phase`、`raymarch_blocky_clouds` 的天空形参、以及 `if (depth == 1.0)` 分叉读的都是同一个 `depth`。在它们之前改成 `1.0`，整条天空路径（大气 / 云 / 雾 / purkinje）就原样复用，不用复制其中任何一行，也不会与第 5、6、8 条的天空重建分叉。
- **判据充分且必要，但不能带 `is_hand`**：本体、世界几何、彩色环段自己都会写 `colortex1`，所以「有深度 + colortex1 真空」只能是记号悬垂（真空天空本来就 `depth == 1.0`，不进来）。若限定成 `is_hand`，第三人称手持那一格的记号（写的是世界深度）贴天空时就会复现同一圈黑边。
- **判据的取舍**：这条把「任何声称占着像素却没有任何 gbuffer 数据的深度」一律当成天空。未打补丁的原版 Photon 对这类像素会走地形分支、按 albedo=0 着色成黑，所以「改成天空」不会比原行为更错；且整块被 `ENCHANTMENT_OUTLINE` 门控，不影响别人的光影包。
- **第 4 条的「描边不写深度」策略不变**：写深度的是旁边的记号层。但第 4 条那句「悬在空中的薄壳写真实深度会吃自阴影 → 外圈压黑」换了形态：记号层不进延迟链、不吃阴影，它只是**改变了 d4 的分支归属**。
- 代价：记号少覆盖的那 ≤1px 仍可能被链尾重绘（仅在与展示框重叠时可见，观感为线条细 1px）。要逐像素对齐只能让记号也吃抖动，但那需要登记给 Iris、颜色写出掩码未必保留（详见 `BUGS.md` B9）。

---

## 11. 第三人称手持描边搬到链前

### 现象 / 目的
同一件附魔物品，第一人称的描边是“洗白、通透、带光晕”，第三人称的却是“配置里那个紫色 + 锐利无光晕”，像两种描边。

### 原理 / 根因
不是颜色不同，也不是粗细不同，而是**时机不同**：

- 第一人称环在 Iris 手部通道内当场进 G-buffer → 吃 d4 自发光 + bloom + ACES；
- 第三人称手持由**实体通道**画（字节码实锤 `GameRenderer.renderItemInHand` 非第一人称直接 `return`，所以它从来不在手通道里），它的环旧时留在**链尾**（`popMatrix` 之后）走 vanilla `position_color` 原始色直出，完全不吃后链。

### 修改（全在 Java 侧，光影侧只依赖两条已有协议）
把已部署的两条光影协议直接复用给第三人称手持那一格：

1. **材质保留号 200**：环走登记给 Iris `BASIC_COLOR` 的管线 → `gbuffers_basic.fsh` 写保留号 → d4 地形/天空两分支直通自发光（不吃太阳/阴影/AO）。
2. **`c1_blend_layers` 禁止半透明层覆盖描边像素**（`BUGS.md` B7）：这一条止住了旧版把环搬进 G-buffer 后的已知回归 —— 本地玩家身体在 solid 之后的半透明幕往 `colortex13` 写一层，会整像素替换掉环（B5）。因为这条保护已经在包里，本次**光影侧无需新增任何功能**。

唯一必须改的一行就是第 10 条那句判据：记号层的悬垂像素不再限定 `is_hand`。

### 解释 / 注意
- **链前窗口绑的就是 G-buffer**（不是主缓冲）。证据链：Iris 把 `iris$endLevelRender`（手部通道 + `finalizeLevelRendering`）注入在 `Matrix4fStack.popMatrix` **之前**，而 `HandRenderer.renderTranslucent` 只换投影矩阵、从不重绑帧缓冲 —— 第一人称环能进延迟链，就说明那个绑定从主帧图一直保到后链之前；`execute` 之后就在这个窗口里。
- **旧结论“挂 execute 之后会被 Iris 盖没”仍然成立**，但原因是那时装的是**未登记给 Iris 的 `hull()` 管线**（写的是 basic 目标颜色），后链一着色整幅洗掉。换成 `shaderHand()`（登记 + 200 协议）后同一路径才真正可用。
- **链前三格不重绘本体**：照抄第一人称配方时把 `drawBody(entry, false, false)` 一起搬了过来，结果第三人称的剑身整条被涂成描边色（实心块，看不到钻石剑贴图），而同一时机下从来不画本体的盔甲格一直是对的 —— 矩阵分层自带一个免费的对照实验。第一人称那一笔是为了盖回剪影向内吃进的半个带宽，且**手部通道**里的重绘会被光影包的 hand program 接管、成为有效的 gbuffer 写入；世界阶段这个时机它走 vanilla 物品管线，落不进 gbuffer，只剩副作用。详见 `BUGS.md` B10「上线后的回归」。
- **观感不可能 100% 相同**：本体（不是环）仍走世界实体路径，吃阴影 / AO；而 hand 通道里的手持被 `hand_depth` 判据免掉了一部分阴影。本体的 albedo 与真实材质号由实体通道写好，d4 照常给它延迟着色，与光影世界融合优先于“看起来发光”。
- 远处小物品的描边现在会带 bloom 光晕（进了延迟链的自然结果），与第一人称一致。

---

*（本文与 `BUGS.md`、长期记忆库 `common_pitfalls_experience` 对应条目一致；如与代码现状冲突，以 `photon_work/shaders/` 与部署 zip 的实际代码为准。）*

