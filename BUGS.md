# Enchantment Outline — Bug 记录（症状 / 根因 / 解决方案 / 教训）

> 项目：Minecraft **26.2** Fabric 客户端模组 `com.outline`（穿戴附魔盔甲 / 手持物品 / 展示框的附魔轮廓增强）。
> 技术栈：Fabric + Mixin + Sodium/Iris；光影测试包 **Photon v1.3b**（补丁版 `photon_v1.3b_occlusionfix.zip`）。
> 说明：本文按问题域分类，逐条记录 **症状 → 根因 → 解决方案 → 可复用教训**。多数条目来自实机验证，标注「已否决」的是踩过的死路，勿重走。

---

## A. 光影遮挡与附魔流光（glint）

### A1. Photon v1.3b 下附魔本体变半透明 / 看穿背景
- **症状**：MC 26.2 + Photon 时，手持 / 展示 / 穿戴的附魔物品**本体半透明**，能看穿背景；换 Complementary 等光影则正常。
- **根因**：Photon 在 `gbuffers_armor_glint.fsh`（`MC_VERSION >= 260100` 分支）把附魔流光写进 `colortex13`（半透明层）并置 `frag_color.a = 0.0`；物品本体也画在同一 `colortex13`（实心 alpha=1）。合成程序 `c1_blend_layers.fsh` 用 `background*(1-a)+rgb` 混合——流光把该像素 alpha 覆盖为 0 后，本体被当成全透明，最终只剩「背景 + 流光」。属 Photon 特定版本已知 bug。
- **解决方案 / 现状**：见 A2 的可用基线；「附魔本体仍透」为遗留瑕疵。
- **教训**：这是**光影侧**问题，模组侧补 glint 不可修复；诊断时先换光影对照，能立刻区分「模组 bug」还是「光影包 bug」。

### A2. 原版附魔流光「透过实体」的遮挡修复（可用基线）
- **症状**：非附魔盔甲 / 实体挡不住附魔物品的流光，流光像贴在屏幕上穿透实体。
- **根因**：glint 写进半透明层后，合成阶段缺少「谁在前面」的深度复核。
- **解决方案（当前认可基线）**：`colortex16` 标记 + `c1` 遮挡复核，且**不加 alpha 判据**：
  1. `gbuffers_armor_glint.fsh` 增设 `location1` 输出 `glint_source_depth = vec4(gl_FragCoord.z, 1, 0, 0)`（存 NDC 源深度 + 存在标记），`RENDERTARGETS 13,16`；`colortex16` 的 format/clear const 放 `/* */` 注释块、格式用 `RGBA16`。
  2. `shaders.properties` 加 `blend.gbuffers_armor_glint.colortex16 = ONE ZERO ONE ZERO`（覆盖写）。
  3. `c1_blend_layers.fsh` 里 `texelFetch(colortex16)`，两端经 `screen_to_view_space_depth` 转视线深度，`glint_info.y>0.5 && front_depth<1.0 && glint_view>front_view+0.05` 时把 `translucent_color.rgb = vec3(0)`。
- **效果**：非附魔盔甲 / 实体能正确遮挡附魔物品，实体本身不透。
- **已否决**：
  - 加 `translucent_color.a < 0.02` 的 **alpha 判据**想保护本体 → 反而把**实体也改透**（更糟），必须去掉。
  - 用 **discard** 清泄漏 → 误杀同一 GLINT 程序下的模组盔甲 shell / 描边，导致变透。
- **教训**：物品 / 实体 / 盔甲 shell 的流光实际**全走 `gbuffers_armor_glint`**（Iris 只有 `ProgramId.ArmorGlint`，无 `gbuffers_glint`）；针对 glint 的判据要区分「清泄漏流光」与「保留本体像素」，任何按 alpha / discard 的粗判据都会误伤共用同一程序的实体。

### A3. 关光影时模组轮廓盖掉原版本体流光（body shimmer）
- **症状**：**关**光影、模组轮廓开启时，手持 / 展示框附魔物品的原版本体流光不显示，关掉轮廓才露出。
- **根因**：`OutlineDeferred.drawList` 的 `drawItems` 用 fullbright 不透明重绘本体 quad；`FeatureRenderDispatcherMixin` 挂在 `renderAllFeatures` 的 RETURN，使 `finishHandAfterItem` 的本体重绘跑在原版 foil（`prepareFoilSubmit`）flush **之后**，在**同屏幕深度**把刚画好的 body shimmer 盖掉。与光影无关。
- **解决方案**：`drawItems(...)` 中当 `!shader && OutlineStyle.glinted(stack) && glintEnabledFor(stack)` 时 `continue` 跳过本体重绘（这层重绘本仅为光影下描边壳不透光而存在，关光影不需要）。光影分支不变。
- **已否决（同深度写不回）**：① `putBakedQuad` 喂 `RenderTypes.glint()`（ENTITY / POSITION_TEX 都试过）因图集 UV / 同深度不显示；② 手动 `addVertex` 与不透明本体同深度被深度测试剔除。（`drawHullGlint` 能显示是因为画在**外扩描边壳**上、与本体不共面。）
- **附带修复**：展示框盔甲按 `OutlineStyle.isArmorItem` 归**盔甲组**（`outlineGroupEnabled` / `Feature.ARMOR`），与 glint 侧 `glintEnabledFor` 分流一致；手持盔甲仍留工具组。

### A4. 遮挡复核补丁读 colortex1 触发 `C1503: undefined variable "colortex1"`（未装 Distant Horizons 时）
- **症状**：装了 `photon_v1.3b_occlusionfix.zip`、**未装 Distant Horizons** 时，光影编译失败：`composite1.fsh: 0(759) : error C1503: undefined variable "colortex1"`（composite1 即 `#include` 的 `program/c1_blend_layers.fsh`）。装了 DH 则不复现。
- **根因**：`c1_blend_layers.fsh` 里 `uniform sampler2D colortex1;` 的声明被 **`#ifdef DISTANT_HORIZONS` 独占**（历史上 colortex1 只作远景水 gbuffer，仅在 DH 下存在）。而 A2 的附魔流光**遮挡复核**补丁在 `#if MC_VERSION >= 260100 && !defined VOXY` 块内**无条件** `texelFetch(colortex1, ...)`（用描边壳 `packedLight=15728880` → colortex1 光照双通道≈(1.0,1.0) 作 front_is_outline 标记，跳过流光回滚消黑缝）——声明与使用的守卫条件不一致，未装 DH 时声明被预处理器编掉、使用点仍引用 → C1503。
- **解决方案**：把 colortex1 声明守卫改成**声明条件 ⊇ 使用条件**的并集，与遮挡复核的使用块取同一守卫：
  ```glsl
  #if defined DISTANT_HORIZONS || (MC_VERSION >= 260100 && !defined VOXY)
  uniform sampler2D colortex1; // distant water gbuffer / 描边光照标记
  #endif
  ```
  改后须重打包 zip 并复制到测试实例 `shaderpacks`（见 H2），杀 KnotClient 释放 zip 锁再 repack，验证前删 `latest.log`。
- **教训**：遮挡复核补丁新读的缓冲，其**声明守卫必须与实际使用守卫取并集**，不能沿用某一其它功能（此处 DH）的独占声明条件；否则「用了却没声明」在缺该功能的用户机上直接编译失败。此类「只在特定 mod 组合下复现」的编译错，先对照报错变量找它的 `#ifdef` 声明块，再比对引用点的守卫条件是否被声明覆盖。

---

## B. 描边深度与遮挡顺序（天空段 / 跨实体 / 抠环 / 黑边）

### B1. 穿戴附魔盔甲「贴天空那圈描边消失 / 变淡」
- **症状**：第三人称穿戴附魔盔甲，描边与**纯天空**重叠的那圈消失或被云 / 大气盖掉；贴地形的段正常。
- **根因**：描边层为不透明 cutout、**不写深度**（写深度会让紧随的本体重画抠环失效、退化成整片填实，见 B3）。而 Photon 这类 deferred 光影靠「深度是否为空（`depth==1.0`）」判定天空（如 `d1_clouds.fsh` 的 `depth_max==1.0`），于是把大气 / 云颜色直接盖在这圈「无深度」的描边像素上。
- **解决方案（当前采用）**：在 `d4_deferred_shading.fsh` 的天空分支里识别描边像素（`depth==1.0 && colortex1.z >= 1e-4`，colortex1 每帧清零、真空天空打包法线为 0），**不合成天空 / 大气**，而是走与地形分支同源的 `get_diffuse_lighting` 重建，并强制 `shadows/ao/cloud_shadows = 1`。
- **教训**：详见本目录末尾「完整案例」——「不写深度（干净但淡）↔ 写深度（扎实但黑边）」是一个三角权衡，最终解法是「不写深度 + 在 d4 天空分支逐项对齐地形着色」。

### B2. 两套附魔盔甲屏幕重叠时，靠前套描边被靠后套吞掉
- **症状**：两个实体的附魔盔甲在屏幕上重叠时，靠前套的描边外轮廓被靠后套「吃掉」。
- **根因**：`EquipmentLayerRendererMixin.renderLayers` 逐件钩子里，本体重画（抠环擦除）用**全局同一 order 档**，靠后套的不透明本体重画会盖到靠前套已画的描边壳像素。
- **判据坑（实测）**：
  1. 传进来的 `PoseStack` 是**模型本地矩阵、平移恒为 0**，拿不到相机距离——用它算远近是空操作，所有实体落同档。
  2. 同一实体的 4 件盔甲是**不同 state 实例**（identityHashCode 各异）但共享同一世界坐标；判「同一实体」要用 `EntityRenderState` 的公开字段 `x/y/z` 相同，**不是** state 实例、**不是**共享 model 实例。
- **解决方案**：从 `EntityRenderState.x/y/z` 取世界坐标，与 `getCameraEntity().position()` 算距离 `d`，按 `d/RIM_WINDOW_RES` 量化成窗口 idx，`rimBase = LATE_RIM_ORDER + (MAX-idx)*STRIDE`，描边壳 `rimBase`、本体重画 `rimBase+1`。近→档高→最后画→其壳不被远套重画碰到 = 靠前套完整。**窗口跨度须 < 深度补层间隙**。
- **教训**：跨实体远近排序要按**实体世界坐标**分窗，不能用 PoseStack 矩阵。

### B3. 「只写深度的天空预留 / 补层」四种候选全部实测否决
- **症状 / 目标**：想让描边在天空处写深度以获得原生着色，同时不破坏抠环、不产生黑边。
- **根因与四条否决**：
  1. 复用**未钉平**的描边壳（错）：副本沿视线前推到盔甲表面之外，把玩家皮肤脸已写的深度顶掉 → deferred 下头盔那圈发黑（盔甲架无皮肤层故正常，「只有玩家不对」是深度被顶掉的强信号）。
  2. 沿视线内沉若干像素让它输给皮肤（旧修法，错）：沿视线位移按「离屏幕中心距离」放大成透视发散 → rim 外多一条淡重影、另一侧缺段。
  3. 单独构造「只沿法线推、不做面内平移」的几何（错）：足迹比可见 rim 小一圈，rim 外缘漏预留，被背景重光照啃成缺角。
  4. 把预留层提到描边之前 + 换「填洞遮罩」（错，已回退）：本体重画抠环用 LESS_OR_EQUAL，只要壳深度先于重画写入，重画就输给预留层 → 整片填实。
- **通用教训**：写深度的辅助几何**要么与颜色层足迹完全相同、要么就别写深度**，且**必须排在一切轮廓颜色与本体重画之后**（order 是全局分桶键）；「只有某类实体不对」的不对称优先怀疑深度判据被顶掉。

### B4. 内侧黑边：补层「贴合表面平面」根治（方向无关）
- **症状**：光影下盔甲接缝 / 内侧边角处，附魔流光经过时触发一圈黑边。
- **根因**：补层薄条若**沿面法线内陷**，背对相机的面会被推前，深度比本体更近 → `c1` / 流光写时自滤的遮挡回滚（`glint_view > front_view + 容差`）误判 → 流光被清 → 黑边。（历史上还把内陷量从 6~11cm 加到 20~30cm 试图躲容差，治标且方向相关。）
- **解决方案**：补层薄条不再沿法线内陷，而是**贴在本体表面平面**（最前端 `z=0`，见 `ArmorModelThickener#barCube` 的 `recessDepth` 分支 `zs={-0.01F, 0.0F}`）：本体像素处补层深度 ≈ 本体深度 → GEQUAL 写回同值 → `front_depth` 不变 → 回滚不误触发 → 无黑边；外圈天空处仍写近深度维持轮廓。**方向无关**。（**2026-11 已被 S4 推翻**：贴平 z=0 会因合成顶点 1-ulp 舍入差在近相机处被当成“更近”，引发流光片状误杀；终版改为整体退到平面后 z∈[-0.02,-0.01]，本条“方向无关”结论仍成立。）
- **教训**：与表面平面「等深」比「内沉躲容差」更稳；但注意——写真实深度会让该像素掉进 d4 **地形分支**吃真实自阴影（见完整案例）。

### B5. 开光影「本地玩家第三人称手持」的描边环被玩家身体吞掉（**核心未解矛盾**）
- **症状**：开光影、第三人称、手持附魔工具，工具环与**玩家自己的身体/手臂**在屏幕上重叠的那一段环消失；换其它实体（僵尸/盔甲架/展示框/掉落物）在前在后都正常。**关光影完全正常**。
- **关键诊断（务必先做）**：
  1. **关掉「原版附魔」开关也一样被吞** → 被吞的是**描边环本身**，不是流光/glint，别再往 glint 方向查。
  2. **排序轴已排除**：`OutlineOrdering`（已随快照回退删除，现有分窗在 `ArmorOutlineRenderer` 的 `rimWindowBase`）的距离分窗日志显示前方更近的盔甲 rim 拿到更高 order（`base=9126358`）比玩家环（`base=9126344`）后画，**改 order 无效**。
  3. 距离基准必须是**相机眼位** `mc.gameRenderer.mainCamera().position()`（`getCameraEntity()` 对本地玩家恒≈0）；展示框/掉落无 `LivingEntity` 持有者，要用 `ItemOwner.position()`。这两个都是**必要但不充分**的修正。
- **根因（早期认知，已被 2026-10 字节码复核推翻）**：曾认为「本地玩家身体由另一支**更晚的实体程序**写 gbuffer，即使环 order 更高也会在 gbuffer 阶段把该像素的材质/颜色覆盖掉」。**不成立**——见下条。不要再按这个方向去换 RenderType / 调 order / 改 d4 判据。
- **根因（2026-10 字节码复核，定论）**：被吞的时机**不在 gbuffer 阶段，而在 solid 之后的半透明幕**。三层事实：
  1. **26.2 是分幕执行**：`LevelRenderer.addMainPass` 顺序 = solidTerrain → `executeSolid` → copyDepthFrom → `executeTranslucent` → `executeOutline` → translucentTerrain → `executeTranslucentAfterTerrain`。
  2. **同一幕内 order 是「分组键」而不是全局序号**：`SimpleFeatureRenderPhase.sortInto` 遍历 `submitsByFeature[]`（按 `FeatureRendererType.id()` 索引的数组），每个 featureType 内部才用 `unbatched` + `batches.values()`。`FeatureRenderDispatcher` 构造顺序 = Shadow(0) Flame(1) **Model(2)** NameTag(3) Text(4) Leash(5) Item(6) **Custom(7)** BlockModel(8) MovingBlock(9) QuadParticle(10) ShapeOutline(11) Gizmo(12)。→ **跨 featureType 的 order 完全无效**（这就是「改 order 无效」的真因，与距离窗口算法无关）。
  3. 环走 `shaderColor()`、**无 BlendFunction** → `hasBlending()==false` → 落 **solid 幕的 Custom 组（id 7）**，晚于实体/方块的 **Model 组（id 2）**。所以 gbuffer 阶段**环一定后画、一定赢**，玩家模型不可能盖它。
- **真正吞掉它的一步**：环**不写深度**（写深度→本体重绘抠环失效整片填实，见 B3），于是紧随 solid 之后的 `executeTranslucent` 里，玩家身上仍会往 **colortex13** 写一层半透明内容；`c1_blend_layers` 用预乘式 `background_color*(1-a) + translucent_color.rgb` **整像素替换**掉该点颜色 → 环（连同它的材质号以外的全部贡献）消失。
- **为什么「只有玩家」**：本地玩家是唯一在 solid 之后仍向 colortex13 写内容的常见实体（皮肤覆盖层 / 披风鞘翅 / 附魔盔甲 glint / 第三方第一人称手臂层，具体是哪一层尚待二分确认，但**都走 colortex13**）。僵尸、盔甲架、牛、展示框、掉落物没有这些半透明层 → 不产生覆盖 → 看起来「不会吞」。关光影走 `OutlineDeferred` **帧末重放**（所有几何之后），没人能覆盖，所以正常。
- **为什么第一人称不中招**：第一人称手臂/手持在 hand 通道，且贴天空时走 d4 天空分支，不会把环压在 translucent 幕之下。
- **已实测否决的改法（勿再试）**：
  1. 环改为 `captureRingOnly` 链尾只画环、平面件环前缘钳制（`extrudeFlatBackward`，见 B6）→ 台阶锯齿 + 朝玩家侧缺口。
  2. 环写深度 → 本体重绘抠环失效、整片填实（B3）。
  3. `bodyDepth()` 只写深度辅助层 → B3 四种候选已全部否决；**该管线与 `OutlineDeferred` 的 `onlyNonFlat/depthOnly` 分支本轮已从代码删除**，不要再加回来。
  4. 把本地玩家手持改走「帧末整条重放」→ 不被吞但**丢 bloom/流光**，用户明确不接受。
  5. 仅把 Photon 补丁部署齐（`repack_photon.ps1` 的 d4 + gbuffers_basic + c4）↔ 只让**流光恢复**（d4 `ENCHANTMENT_OUTLINE` 地形分支生效），**环被吞依旧**。
- **当前基线**：`SubmitNodeCollectionMixin` 在开光影时走 `OutlineInlineRenderer.submitItemInline`（环→本体满亮重绘→原版流光三段内联）。轮廓干净、有流光，唯一残留就是 B5 本身（重叠段环消失）。
- **教训**：以后遇到「只有本地玩家不同、只有开光影不同」的描边问题，先分清**三层**：(a) order 排序（`OutlineOrdering` 日志可证）；(b) gbuffer 跨程序覆盖（order 管不到）；(c) d4 着色/补丁（流光层）。三者对称破了再改代码，不要交叉怀疑。

### B6. 平面物品环「只朝后挤出 / 前缘钳制」→ 台阶锯齿 + 朝玩家侧缺口（已否决）
- **症状**（用户截图实锤）：开光影第三人称手持钻石剑，**朝玩家那一侧描边整段缺失**，另一侧描边呈**忽粗忽细的台阶锯齿**。关光影正常。
- **做法**：环-only 链尾重放（不重绘本体，以保住 bloom）+ 把环盒前缘钳到本体平面之后（`FLAT_RING_FRONT_CLAMP_Z=7.5`），指望**靠 Photon 已写好的本体深度自动剔掉环的内半圈**。
- **根因**：平面件剪影是按 **16×16 贴图 alpha** 追出来的，边界本身就走像素台阶；用**逐像素深度测试**再去裁内半圈，两套台阶叠加 = 锯齿。而朝玩家那侧又叠了玩家身体深度 → 被多剔掉一段 → 缺口。「环的边缘」因此变成取决于视角与深度的函数，而不再只由剪影决定。
- **铁律（写代码时就守）**：
  1. 描边环的几何**只允许「本体剪影等比外扩」**一种形态，**永远不要**给它引入任何深度相关的裁剪/钳制/挤出。
  2. 要遮住环的空心中心，**唯一正解是不透明本体重绘**（靠画家顺序覆盖），不是深度剔除。
  3. 任何「为了配合它而改 `OutlineGeometry.box`」的新参数都属于本类回归，直接否。
- **代码现状**：`OutlineGeometry.box` 只剩单参数形态（`hull.maxZ()`），`OutlineDeferred.drawHulls` 只剩 `(entries, renderType, fullAlpha)`，注释里已写明禁用理由。

### B7. B5 的修复：c1 半透明合成时保护描边像素（2026-10，光影层解法）
- **思路**：既然 Java 侧怎么排都会被更晚的**半透明幕**覆盖（B5 定论），就在**光影层**让合成这一步放弃覆盖：描边像素上丢弃 `translucent_color`。
- **落点**：`photon_work\deploy\c1_blend_layers.fsh`（**必须是 live 550 行基线**，见 H2；`photon_work\shaders` 下那份 675 行属另一代 Photon，部署会降级）。
- **代码**（紧跟 `vec4 translucent_color = texelFetch(colortex13, texel, 0);` 之后）：
  ```glsl
  if (refraction_data == vec4(0.0)) {
      uint outline_material = uint(
          255.0 * unpack_unorm_2x8(texelFetch(colortex1, texel, 0).y).y
      );
      if (outline_material >= 198u && outline_material <= 202u) {
          translucent_color = vec4(0.0);   // 半透明层不得覆盖描边壳
      }
  }
  ```
- **判据为什么充分且安全**：`colortex1` 只记录该像素**最近的不透明表面**。环用 GEQUAL 且不写深度，能写进 colortex1 就说明它确实在所有不透明表面之前；被实体挡住时深度测试失败、材质号保持背景 → 不会误伤。
- **通道/容差与 d4 严格同源**：d4 是 `material_mask = uint(255.0 * data[1].y)`，`data = mat4x2(unpack(gbuffer_data_0.x/.y/.z/.w))`，故 `data[1].y == unpack_unorm_2x8(colortex1.y).y`；容差 `198..202` 沿用 d4 的理由（`uint(255.0*x)` 的 float32 舍入会把 200/255 落到 199）。
- **两个必须守的细节**：
  1. 水面像素（`refraction_data != vec4(0.0)`）必须跳过，否则破坏水折射合成。
  2. `colortex1` 的**声明守卫必须与使用条件取并集**（`defined DISTANT_HORIZONS || (defined ENCHANTMENT_OUTLINE && !defined VOXY)`），否则未装 DH 时声明被预处理掉、使用点仍引用 → `C1503`（A4 的教训）。
- **与 A2 的 colortex16 复核不冲突**：A2 那块只在 `translucent_color.a <= 0.0` 时替换 rgb，本块直接清零，二者可共存。
- **部署**：`repack_photon.ps1` 的 `$map` 新增 `c1_blend_layers.fsh` → `photon_work\deploy\c1_blend_layers.fsh`。
- **验证要点**：开光影第三人称手持附魔工具 ↔ 玩家身体/手臂重叠处轮廓完整且仍有流光；其他实体前后遮挡不回退；水面/玻璃不出现异常。

### B8. 世界重放的「三段配方」不可拆：拆任一段分别导致填实/变粗/丢流光/闪烁（2026-10）
- **配方（唯一基线，开/关光影共用）**：`drawHull`（环） → `drawItem(entry, true, true)`（本体满亮不透明重绘 → 补画原版流光），逐条记录交错。开光影额外只做两件状态恢复：`bindMainDepth()`（重绑主目标颜色+深度 FBO）与 `pushDepthBiasToCamera()`（视空间 +Z 推 0.02 格，**只包住本体重绘**，环不推——见 L 段）。
- **拆第 2 段（本体重绘）→ 填实/变粗**：环的几何是**实心剪影等比外扩**（每个实心格都出 hull），中心是被填满的；必须靠一次不透明本体重绘盖上去，才有 (剪影+外扩) − (本体) = 最外圈空心轮廓。删掉它 → 物品被描边色整块填实。**不要再用“inset 只有 0.02 所以不需要重绘”来论证它可以删** —— 那是把“环带内沿”当成了“环的中心”，两件事完全不同。
- **拆第 3 段（补流光）→ 丢流光**：重绘本体必然盖掉原版流光（开光影下流光已在 colortex16 合成到屏幕），必须在这一步补回来。
- **拆 `pushDepthBiasToCamera` → 开光影高频闪烁**：重绘的本体与原版本体**完全共面**，原版深度带 Photon TAA 逐帧抖动、我们的重绘不带 → 同批像素逐帧交替胜出。polygon offset 的 units 步进压不住 ~1e-3 的抖动，只能用 world epsilon 平移。**该偏置与“本体重绘”绑定：只要重放里有本体重绘，开光影就必须推；关光影无 TAA 抖动，不要推。**
- **不要在链尾重设 viewport**：`_viewport(0,0,target.width,target.height)` 会把 Iris 后处理阶段的视口强行改回主目标尺寸 → 环的投影被拉伸 → 描边变粗/位置偏移。关光影从不设 viewport，所以正常。
- **不要为了“和关光影一致”把链尾改成只画环**：那条路会同时踩上面第 2、3 条（填实 + 丢流光），`BUGS.md` B5「已实测否决」第 4 条早已记录过。
- **偏置的适用范围**：只给「本体重绘」，绝不给环（早期版本给环也推过，已被 L 段证伪）。

### B9. 开光影 · 第一人称环「贴天空那圈黑边」（深度记号的悬垂像素）
- **症状**：开光影、第一人称手持附魔物品，环的背景是天空时外沿贴着一圈黑边；背景是地形的段正常，关光影正常。
- **根因**：为修「展示框重叠啃手环」加的**深度记号层**（`HandDepthMark`）与彩色环不是同一次光栅化：记号走 vanilla `core/position_color`、**不带**光影包在 `gbuffers_basic.vsh` 里给彩色环加的 TAA 逐帧亚像素抖动，彩色环带 → 两者覆盖面差 ≤1px（TAAU 下按 gbuffer texel 量化，可到 2~3 屏幕像素）。多出来那条像素**有手的深度**（`depth < hand_depth` 0.56）**却没有任何 gbuffer 数据**（`colortex1` 每帧被 `colortex1Clear` 清成 `vec4(0)`），于是 d4 不再把它当天空（`depth != 1.0`），而是落进**地形分支**按「未知表面」做延迟着色（albedo=0、法线退化）→ 黑；再经 TAA 时域平均 → 一圈稳定黑边。本体、世界几何、彩色环段自己都会写 `colortex1`，所以「有手的深度 + colortex1 真空」是这一类像素的**充分且必要**判据。
- **解决方案（光影层）**：`d4_deferred_shading.fsh` 在 `fix_hand_depth` 之后、一切空间换算之前，把这类像素的深度复位成 `1.0` → 下面整条天空路径（大气 / 云 / 雾 / purkinje）原样复用，观感与加记号层之前逐像素相同。真空判据抽成 `enchantment_outline_has_gbuffer(vec4)`，与天空分支的描边成员判据同源（SHADER_OPTIMIZATIONS 第 6 条）。
- **后续修正（B10 上线时）**：复位判据从「`is_hand` && colortex1 真空」改成「`depth < 1.0` && colortex1 真空」。原因：第三人称手持那一格的记号写的是**世界深度**，`is_hand` 为假，只认 `is_hand` 会让它贴天空时复现同一圈黑边。
- **已否决 / 未采纳**：
  1. 让记号也吃同一份抖动（登记给 Iris）——只有这样才能拿到 `gbuffers_basic.vsh` 的抖动，但 Iris 会用光影包的管线接管目标状态，颜色写出掩码 0 能不能保留未确认；一旦丢掩码，记号那一趟就把环色重新涂回剪影内（本体重绘抠环白做，B3）。
  2. 环自己写深度（同一趟、天然对齐）——本体重绘抠环会失效、描边退化成实心片（B3/B8）；要保住抠环就得把重绘的深度判据放开，那会连带放开真实遮挡关系。
  3. 把记号向内缩 1~2px 避开悬垂——环带总共就 2~3px 宽，直接把可见线条吃掉。
- **教训**：任何「足迹应当与彩色层完全相同」的辅助几何，只要不走同一个 program，就必然吃光影包的顶点抖动错位；而**写深度的辅助层会改变 d4 的分支归属**，必须同时为它落在真空上的那一部分准备兜底（本例：复位成真空天空）。

### B10. 开光影下「自己第三人称手持」与第一人称观感不一致（链尾不吃后链）
- **症状**（用户两张截图）：同一件附魔剑，第一人称的描边白、细、带光晕；第三人称的描边是配置里那个紫菫色、锐利无光晕，像两种描边。
- **根因（字节码实锤，不是颜色也不是粗细）**：`GameRenderer.renderItemInHand` 开头就是 `cameraType.isFirstPerson()`，非第一人称直接 `return` —— 第三人称看到的持有物品是**实体通道**（`AvatarRenderer.renderRightHand` 一路）画的普通世界几何，所以它进世界表、从不进手表。而它的描边旧时整条留在**链尾**（`popMatrix` 之后）走 vanilla `position_color` 原始色直出，**完全不吃 bloom / ACES**；第一人称环那么早在 Iris 手部通道内就进了 G-buffer。颜色差就是后链差。
- **解决方案（Java 侧三处 + 光影侧一行）**：
  1. `PassView` 加第三格 `HELD_IN_WORLD`（落点轴的真实语义就是时机，不是人称）；`OutlineQueue` 把「自己第二 / 三人称手持」从 `PENDING` 分流到 `HELD_PENDING`（判据：`THIRD_PERSON_*_HAND` 且 `HeldEntityContext.isStrictlyLocalPlayer()`），开光影走链前当场重放，关光影与 `PENDING` 并成**一份**画家顺序重放（否则手持与展示框重叠时「近者的环晚于远者的本体」会被拆散）；
  2. `CellMatrix` 开光影走新的 `held_in_world/ShaderHeld*` 三格：**环**的配方与 `first_person/ShaderFirst*` 全同（走 `shaderHand()` 登记给 Iris、不推深度偏置），但**不重绘本体** —— 这一条是上线后改的，见下「上线后的回归」；
  3. 时机用**已有的 `FrameGraphBuilder.execute` AFTER 锚点**（不新增注入），深度记号改走 `HandDepthMark.stampIntoCurrentTarget`（不能 `runOnMainDepthBuffer`：它会重绑 FBO 并把视口改成主渲染目标尺寸，把帧图当前 pass 的绑定与缩放弄丢）；
  4. 光影侧只把 B9 的复位判据去掉 `is_hand` 依赖（见上条后续修正）。
- **为什么链前那个窗口真能进 G-buffer**：`iris$endLevelRender`（手部通道 + `finalizeLevelRendering`）注入在 `popMatrix` **之前**，而 `HandRenderer.renderTranslucent` 只换投影矩阵、从不重绑帧缓冲 —— 第一人称环在那里面能吃到延迟链，就说明绑定从主帧图一直保到后链之前；execute 之后就落在这个窗口里。**旧结论“挂 execute 之后轮廓会消失”仍然成立**，但当时用的是未登记给 Iris 的 `hull()` 管线（写 basic 目标颜色），后链一着色就洗掉；换成 `shaderHand()` + 材质 200 协议后同一路径才真正可用。
- **已知取舍（用户选定：只搬描边 / 仅自己第三人称）**：
  1. **本体**仍走世界实体路径，吃阴影 / AO；而 hand 通道里的手持被 `hand_depth` 判据免掉一部分阴影。物理上不可能完全相同，本次只把**环**搬到链前。
  2. 别人手持 / 盔甲架 / 展示框 / 掉落保持链尾现状（它们的颜色与关光影逐像素一致这条优先）。
  3. 远处小物品的描边现在会带 bloom 光晕（进延迟链的自然结果），与第一人称一致。
- **已部署的两条光影协议为这次铺了路**：材质保留号 200（d4 地形/天空两分支直通自发光）与 `c1_blend_layers` 禁止半透明层覆盖描边像素（B7）。后者正是旧代把第三人称手持环搬进 G-buffer 时踩过的坑（被玩家身体的 `colortex13` 半透明幕整像素替换），现在这条保护已在包里。
- **教训（首版）**：「两个视角下同一件东西观感不同」先查**落在哪一时机**（后链前 / 后链后），再查颜色与几何；后者在两条路径上往往是同一个调用（本例两边都走 `OutlineColor.colorAt(Feature.HELD, …)`）。
- **上线后的回归（2026-11，用户两张截图）**：颜色与亮度确实对齐了，但第三人称的**剑身整条被涂成描边色**（实心块，看不到钻石剑的青蓝贴图结构），而同一张图里的**头盔一切正常**。
  - **定位靠的是矩阵内部的现成对照**：同一时机、同一份几何，`ShaderHeldArmor` 从来只画环 → 一直是对的；`ShaderHeldTool` / `ShaderHeldPack3d` 比它多一句 `drawBody(entry, false, false)` → 坏的就是这一笔。（与 D1 的「实心块」同症状、不同因：那条是 shader key 选错导致 alpha 遮罩失效，这条是多画了一层不该画的东西。）
  - **为什么第一人称需要这一笔、第三人称不需要**：第一人称剪影追出的条带向内也吃进半个带宽，那一窄条必须盖回来，而**手部通道**里的本体重绘会被光影包的 hand program 接管、成为有效的 gbuffer 写入；世界阶段（execute 之后）这个时机再画一遍走的是 vanilla 物品管线，落不进光影认的 gbuffer 表面数据，结果只是把那一整片弄成描边色。第三人称的本体是**实体通道**画的普通世界几何，贴图 albedo 与真实材质号早就写好了，根本不需要盖。
  - 这也正好回到用户选的范围：**只搬描边**，本体交给世界实体路径。
- **教训**：搬一格时不要连「那一格里为另一格的历史问题打的补丁」一起搬过去 —— 配方相同 ≠ 补丁相同，先问这一格到底需不需要那个补丁；而矩阵分层的好处就在这里：同一时机、同一管线的另一格就是一个免费的对照实验。

---

## C. 描边几何与剪影

### C1. 装备盔甲轮廓出现「幽灵手臂 / 部件」且躯干几乎看不见
- **症状**：胸甲等轮廓出现脱节的部件轮廓，躯干轮廓极弱。
- **根因**：对整模型**绕实体原点等比 `scale(s,s,s)`**——近原点的躯干放大极少、远离原点的手臂 / 腿被按比例甩开成脱节轮廓。
- **解决方案**：改为 glint 式**逐 cube 原地加粗**。新增 duck `ModelPartAccessor`（读 cubes/children）+ `CubeAccessor`（读 u/v/extra/mirror/tex/directions），配 `@Mixin(ModelPart)` 与 `@Mixin(ModelPart$Cube)`（后者 `@Inject(<init>, RETURN)` 捕获 15 个构造参数）；`ArmorModelThickener` 递归深克隆部件树，每 cube `min-=off, size+=2*off`，克隆时用 `PartPose` 冻结当前姿态、`SnapshotModel.setupAnim` 置空（提交前再 `setupAnim(state)`）。
- **注意**：`ModelPart` 是 final，强转访问接口需 `(ModelPartAccessor)(Object)`。物品描边仍走 hull 路径。

### C2. 马铠 / 马鞍等非人形镂空盔甲：fill 胀成 blob、trace 描内线
- **症状**：马铠 / 马鞍等非人形实体的附魔轮廓要么胀成实心白色 blob，要么线条又乱又偏移。
- **根因**：剪影算法对「带镂空的大平面盒」不适配——`FILL` 沿 alpha 剪影向四周胀会把贴图里被包住的透明洞（镂空）从两侧胀到相连 → 填成实心 blob，cutout 抠不掉；`TRACE` 对任何「实心↔空」相邻都出条 → 6 个面 + 贴图内洞全描边 → 线乱。
- **解决方案**：新增 `OutlineTracer.traceOuter`——先把与栅格边界连通的空格泛洪标记为「外部」，只在「实心→外部空」的边上出条（越界视为外部），排除 enclosed 洞。`ArmorModelThickener` 用枚举 `Silhouette{TRACE,FILL,OUTER}`；`ArmorOutlineRenderer` 按佩戴者择路：`deferFaceRings`（开光影 + 人形非盔甲架）= TRACE，其余人形 = FILL，非人形实体 = OUTER。
- **教训**：镂空贴图的大平面几何，膨胀填充会填洞、逐边追踪会描内线；「只留最外轮廓」须用泛洪区分外部空腔与内部洞。

### C3. 玩家脸部开口那一圈描边（黑圈 / 漂浮）
- **症状**：开光影的玩家头盔面部开口那一圈发黑，或帧末重放时变成以玩家为中心放射的巨大漂浮方框。
- **根因**：那一圈像素的深度值属于**皮肤脸**（EMF/CEM 头部附加模型凸在盔甲前面板之前），deferred 光影按皮肤位置重建坐标打光 → 黑；同一件盔甲放盔甲架正常（无皮肤层）。把描边颜色层深度测试放开成 AlwaysPass、按法线抬深度都无有效结果。
- **解决方案（用户选择）**：开光影且佩戴者不是盔甲架时**直接不画那一圈**（纯减法过滤，不动几何也不改时序）。
- **已否决**：任何「抬升 / 位移描边去抢深度」的写法（整圈沿视线前移、按面对齐度沿法线抬升）都导致轮廓线混乱——`SURFACE_RAISE_PIXELS` 必须保持 `0.0F`。若将来要显示它，需时序修法（把描边推迟到玩家模型层之后），届时仍禁止位移硬压。

### C4. 描边位移一律禁止；对角副本只投影到屏幕平面且不恢复长度
- **教训**：面内位移只取屏幕平面内分量、**不恢复长度**（真对角线 `±t1±t2` 投影）。已否决的错法：投影后恢复长度（撕角）、按视线在两切线轴投影定铺开量（正对相机的面铺开量归零 → 断角）。「沿法线抬在屏幕上不动」是错的——法线只有正对相机时才与视线轴重合，俯仰 / 侧转 30~60° 时法线有很大的屏幕平面内分量，会把薄条推向旁边。

---

## D. Iris 管线 / 顶点格式 / shader key

### D1. 自定义管线选错 shader key → alpha 遮罩失效 → 描边变实心块
- **症状**：开光影后描边画成实心块，关光影正常。
- **根因**：`assignPipeline(pipeline, "BASIC_COLOR")` 映射到 Iris 的 position+color 程序，**根本没有纹理采样器** → Sampler0 的 alpha 不参与、discard/cutout 无从发生。**不是「光影换掉了我们的 fsh」**——是选错了 key。
- **解决方案**：需要 alpha 遮罩的自定义管线注册到 `ENTITIES_CUTOUT`（Iris 实体 cutout 程序：采样 Sampler0、执行 `ALPHA_CUTOUT` discard、且留在实体通道内，collector 的 order 与本体先后关系得以保留）。配套：Iris 实体程序输出 `texture × vertexColor`，若要纯色轮廓必须绑「RGB 全白 + alpha 抄自原贴图」的派生遮罩纹理（绑原贴图会得到「原贴图颜色 × 描边色」的发暗结果）。

### D2. Iris 下描边管线用 BLOCK 顶点格式 → 整圈变黑
- **症状**：开光影后整圈轮廓被光照乘成黑色。
- **根因**：Iris 的 `ENTITIES_CUTOUT` 程序拿顶点法线算漫反射；`BLOCK` 格式无法线属性 → 法线读为 0 → 变黑。
- **解决方案**：顶点格式必须用 **`ENTITY`（`DefaultVertexFormat.ENTITY`，含 Normal/Overlay）**。

### D3. 手发 ENTITY 顶点崩溃 `Missing elements in vertex`
- **症状**：用 `armorOutline` 管线手发描边环时 `IllegalStateException: Missing elements in vertex`（`BufferBuilder.endLastVertex`）。
- **根因**：MC 26.2 的 `DefaultVertexFormat.ENTITY` 含 **6 个元素** Position/Color/UV0/**UV1(overlay)**/UV2(lightmap)/Normal，只写 5 个（漏 UV1）即崩。
- **解决方案**：每顶点写齐 `addVertex(pose,x,y,z).setColor(int).setUv(f,f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(15728880).setNormal(pose,nx,ny,nz)`；法线必须给有效单位向量（否则 Iris 下读 0 算黑）。查元素名：`javap -c -p DefaultVertexFormat` 看 `<clinit>` 的 `ldc` 字符串顺序。

### D4. 半透明混合陷阱
- **教训**：不透明直写（不开混合）——盔甲架靠不透明本体覆盖实心壳成 rim；若改成半透明会被推迟到本体之后的半透明通道渲染而整片填实。

---

## E. 收集器提交与 order 排序

### E1. 附魔 + 锻造盔甲丢失锻造纹饰（trim），且时好时坏
- **根因**：`ArmorOutlineRenderer` 把「本体重画」与「纹饰补画」提交到**同一个 order 桶**（`rimBase+1`）。MC 26.2 的 `ModelFeatureRenderer$Submit` 实现 `BatchableSubmit`，`batchKey()=renderType`；`SimpleFeatureRenderPhase` 按 batchKey 把同桶节点拆进同一个 `batches` **HashMap**，flush 时按 HashMap 迭代顺序画——既非插入顺序也非整数 order → 本体可能排在纹饰之后盖掉纹饰。
- **误判点**：以为「同 order 桶内按提交插入顺序绘制」——该假设只对**相同 RenderType（同 batchKey）**成立，对不同 RenderType 不成立。
- **解决方案**：给需要严格先后的两类 RenderType 分配**不同 order 桶**——`RIM_WINDOW_STRIDE` 由 2 扩到 3，本体 `rimBase+RIM_BODY_SLOT(1)`、纹饰 `rimBase+RIM_TRIM_SLOT(2)`，靠桶间全局排序保证纹饰画在本体之上。注意 stride 变大后确认最大窗口基址仍低于 `LATE_RIM_DEPTH_ORDER` 留出的间隙。

### E2. `submitItem` 里 `this` 是 `OrderedSubmitNodeCollector` 而非 `SubmitNodeCollector`
- **症状**：在 `SubmitNodeCollectionMixin.submitItem` HEAD 里写 `((SubmitNodeCollector)(Object)this).order(...)` → 运行期 `ClassCastException`（第一人称路径直接崩帧）。
- **根因**：MC 26.2 里 `SubmitNodeCollection` 实现的是 `OrderedSubmitNodeCollector`，**不是** `SubmitNodeCollector`；`order(int)` 定义在 `SubmitNodeCollector` 上。
- **解决方案**：内联提交自定义几何 / 轮廓时，把 `this` 直接强转 `(OrderedSubmitNodeCollector)(Object)this` 传给 `OutlineGeometry.submitHulls/submitHullGlint`（其首参就是 `OrderedSubmitNodeCollector`，内部只调 `submitCustomGeometry` 不调 `order`）。HEAD 注入天然排在本体提交之前 = 背景环效果，无需显式 order。

---

## F. 帧末重放 / 姿态 / 矩阵

### F1. 帧末重放几何「尺寸 / 位置完全飞掉」（巨大漂浮方框）
- **症状**：盔甲描边薄条帧末重放时被画成天空里十几个巨大方框。
- **根因**：① `RenderSystem.getModelViewMatrixCopy()` 在提交瞬间是**上一次上传遗留的全局 modelView**，不含当前实体变换与 1/16 缩放；② 传进渲染器的 `poseStack.last().pose()` **本身已是 model→eye**（含实体变换与 0.0625 缩放），再乘一次全局 modelView = 重复变换；③ 模型根零件姿态靠遍历（`translateAndRotate`）施加，帧末重放不走遍历，必须自己乘 `partToLocal(root)`。
- **解决方案**：重放矩阵 = 提交瞬间的 PoseStack 栈顶矩阵 ×（根零件及各级子零件的 translateAndRotate）；**绝不用 `RenderSystem.getModelViewMatrixCopy()`** 参与 model→eye 换算。
- **教训**：凡「提交期缓存矩阵、稍后即时重放」，都要核对：栈顶矩阵处于哪个空间、全局矩阵是否被重复乘、遍历施加的零件姿态是否补齐。

### F2. flush 姿态拷贝禁止主动重摆原始模型（马铠偏移回归）
- **症状**：修狼铠走动抖动时，把已修好的马铠带回旧的偏移。
- **根因**：`SnapshotModel.setupAnim` 在把原始零件姿态拷进克隆零件之前，额外调 `original.setupAnim(state)` 主动重摆原始模型，引入与本体不一致的时序副作用。
- **解决方案**：`SnapshotModel.setupAnim` 只遍历 `poseLinks`、用 `loadPose` 把 source 的 9 个姿态分量拷进 target，**绝不主动对 original 调 setupAnim**。狼铠走动抖动应另寻他法，且改动须保证马铠静止贴合不回退。

---

## G. 第三方模组兼容

### G1. EMF 替换狼模型致零件名变 `EMF_head2`，按精确名跳过失效
- **症状**：想删狼（狗）铠面部描边，用精确匹配子零件 key 跳过原版 `"head"` 无效。
- **根因**：装了 EMF(Entity Model Features)，狼模型被替换成自定义零件树，真正头部是嵌套在 `body→EMF_body→EMF_head2` 下的 `EMF_head2`（58 个描边 cube）；原版 `"head"` 已非可见几何来源。
- **解决方案**：跳过判据从 `Set` 精确匹配改为 `Predicate<String> name -> name.contains("head")`（命中则整棵子树连同耳 / 眼 / 鼻略过），且仅在 `state instanceof WolfRenderState` 时启用，其余佩戴者传 `name -> false`。
- **教训**：涉及第三方模型替换模组（EMF/ETF/Optifine 系）时零件名不再是原版名，应按「名字包含」关键字匹配或先 dump 零件树确认真实 key，勿硬编码原版零件名。

### G2. Punchy 第一人称盔甲自绘需专用兼容
- **要点**：Punchy 等第三方本体渲染器逐件用 `armorCutoutNoCull + submitModelPart` 画第一人称盔甲（不走 `renderLayers`）。`submitFirstPersonArmorOutline` 复用同一套加粗逻辑，只把该件逐 cube 加粗克隆、经复制的栈顶 PoseStack 提交到本体之后；Punchy 用自有 duck 把动画变换矩阵存在 ModelPart 上（非 x/y/z/rot 字段），需 `copyPunchyExplicitTransform` 把该矩阵克隆过来，摆臂时保持贴合；duck 缺失 / 改名时静默跳过。

### G3. 存在光影兼容问题的第三方模组光效可禁用
- **决策**：某些第三方模组的发光 / 光效与光影管线冲突且不可控时，允许禁用其光效以保整体正确性。

---

## H. 光影补丁构建与部署（Iris / PowerShell / zip）

### H1. Iris 光影补丁「静默失效」坑集
1. **ProgramId 死代码**：Iris 只有 `ProgramId.ArmorGlint("armor_glint")`，无 `gbuffers_glint`；补丁新增的 `gbuffers_glint.*` 是死代码。
2. **格式 const 必须放 `/* */` 注释块**、不能写成活动 GLSL：`const int colortexNFormat = <TOKEN>;` 须置于块注释中（与 `/* RENDERTARGETS */` 同机制，Iris 文本扫描读取）。写成活动代码则 Iris 不会把 `RGBA16F/RGBA16/RG32F` 等 token 预定义成宏 → GL 编译报 `undefined variable`。token 只认 Photon 已用的（`RGBA16/RGBA16F/RGB16F/RG16F/R32F`）。GLSL 里中文注释无害。
3. **`shaders.properties` 严禁非 ASCII（中文）注释**：Iris 对该文件跑 C 预处理器 `org.anarres.cpp`，遇中文 `#` 注释报 `Bad token` → 整个 `#if MC_VERSION` 属性预处理失败（连 blend / 自定义 uniform 全乱）。properties 注释只能 ASCII 英文。
4. **逐维度 program 副本**（`world0/world1/world-1/gbuffers_armor_glint.fsh`）只是 `#include "/program/同名"`，改基础 program 文件即自动生效。
5. **`colortex1Clear` 生效位置**：真正生效的是在 `gbuffers_all_solid.fsh` 的注释块里声明 `const bool colortex1Clear = true; const vec4 colortex1ClearColor = vec4(0.0)`；`buffers.glsl` 里的同名声明只随 `final.fsh` 编入、对 gbuffer 目标不生效。

### H2. 部署 / 重打包流程陷阱
- **部署副本**：重打包工作区 `shader\` 的 zip 后必须复制到测试实例 `shaderpacks`（`C:\A-A Idea\IdeaProjects\A-A minecraft\shaderpacks`）并比对 SHA256；客户端加载旧拷贝会让验证完全失真。
- **zip 条目分隔符**：重打包须用 `ZipArchive` 手动 `CreateEntry` 并把 `\` 替换为 `/`（`Compress-Archive`/`CreateFromDirectory` 写反斜杠条目名，Java zip 读取器不识别为路径分隔）。
- **进程锁与日志混淆**：重打包前须杀掉所有残留 KnotClient 进程（进程会锁住 zip）；验证前删 `latest.log`，否则多客户端共用同一 runDir 日志会混入旧报错。
- **repack 映射**（`repack_photon.ps1`）：目标 `photon_v1.4.zip`（实例 `config/iris.properties` 里实际启用的就是这个，早期脚本写的 `photon_v1.3b_occlusionfix.zip` 是旧包）。当前部署四份**已从 live 包 re-base 过**的文件：`d4_deferred_shading.fsh`、`gbuffers_basic.fsh`、`c4_taa_exposure.fsh`、`c1_blend_layers.fsh`（最后一份只存在于 `photon_work\deploy\`，是 live 550 行基线；`photon_work\shaders\program` 下那份是 675 行另一世代，**不可部署**）。`photon_work` 里其余文件属于**另一代 Photon**（还带 `include/surface/material_masks.glsl`、`program/c14..c17`，`gbuffers_all_solid.fsh` 是 14449 vs 12255 字节），整树部署会静默降级。要改哪一个，先从 live zip 抽到 work 树再进 `$map`。仅改 Java 无需 repack。
- **IDE 分析滞后**：`GetProblems`/IDE 可能滞后报旧符号，以 `gradlew compileJava` 为准。

---

## I. 完整案例：穿戴附魔盔甲「贴天空描边偏淡 ↔ 内侧黑边」三角问题

这是本项目拉扯最久的一类问题，本质是一个**不可能三角**，值得完整记录以免重蹈。

### 背景与三个候选状态
- **状态①：不写深度 + d4 天空分支重建**（干净、无黑边，但贴天空段偏淡）。
- **状态②：写真实深度补层**（天空段走原生完整地形着色、扎实有辉光，但引入黑边）。
- **状态③：加亮度 / 自发光 / 提纯 / 封顶**（试图把淡的抬亮）。

### 逐条排除的死路
1. **「淡是因为对天空透」**——错。在 d4 天空分支强制输出炽烈纯红 `vec3(30,0,0)` 做诊断，红色**完全不透** → 证明那圈描边像素不透明，「淡」是**与亮天空的对比度**问题，不是透。
2. **「用再亮都不透的实线」**——机制解释：d4 输出线性 HDR，下游过 **ACES** 色调映射，对高亮去饱和压向白点。淡紫 `#D088FC` 色度低，加亮 → 变白 → 与白天空无法分辨 → **越加越淡**。「再亮都不透」的本质是**够饱和**（纯红靠 G,B=0 在任何天空下都跳得出）。→ 状态③ 撞 ACES 白点 / 串色，否决。
3. **「天空门控补层：补层 fsh 里 `texelFetch(depthtex1)` 只在纯天空像素写深度」**——**写不出来**。补层跑在实体 gbuffer 阶段，是 Minecraft **core shader**（`armor_outline.fsh` 只绑 `Sampler0`，`BindGroupLayouts.SAMPLER0_SAMPLER2` 里没有场景深度），Iris 不会给 core 管线绑 `depthtex0/1`；且采样正在写的深度缓冲是读写反馈环。固定管线深度测试也无法表达「已存值恰为天空 far」。
4. **「用 depthtex 索引隔离（d4 读 depthtex1、c1 读 depthtex0）」**——不可行。描边是不透明实体 → 同时进 depthtex0 与 depthtex1，且 `depthtex0 ⊇ depthtex1`，无法做到「对 d4 可见、对 c1 隐藏」。
5. **写真实深度（状态②）为什么仍黑边**——补层「贴合表面平面」能解决 **c1 回滚型**黑边（`front_depth` 不变），但**贴纯天空**那圈是一层悬在空中的薄壳、背后无实体面 → d4 地形分支对它算**真实日光自阴影**（玩家自身遮挡该空气点的阳光）→ 外圈被压黑。**这才是黑边的真正根因**，与「深度写在哪」无关，天空门控救不了。

### 最终采用方案（状态① 的彻底化）
在 `d4_deferred_shading.fsh` 的天空重建分支里，**逐项对齐地形分支的着色**（不写深度 → 不吃自阴影 → 不黑）：
1. **补镜面高光**：`get_specular_highlight(oMaterial, oNoL, oNoV, oNoH, oLoV, oLoH) * light_color`，`oLoH = oLoV*oHalf + oHalf`（与地形分支同式）。此前天空段唯一缺的着色项就是 specular。
2. **保色相的亮度下限**（消除「某些视角变淡」）：specular 是唯一剧烈随视线 / 法线变化的项，掠射 / 法线背对半向量时 ≈ 0 就掉回接近纯漫反射 → 那几个视角闪淡。给天空段描边一个下限：
   ```glsl
   float oLuma = dot(fragment_color, vec3(0.2623, 0.6780, 0.0595)); // rec2020 亮度
   const float OUTLINE_SKY_MIN_LUMA = 1.2;                          // 可调旋钮
   if (oLuma > 1e-5 && oLuma < OUTLINE_SKY_MIN_LUMA)
       fragment_color *= OUTLINE_SKY_MIN_LUMA / oLuma;              // 纯缩放、保色相
   ```
   `shadows/ao/cloud` 仍强制满（不写深度 → 不吃阴影图）。

### I-补（2026-10）：「一些视角变虚」的独立根因——法线被写死，不是天空/地形分叉
上面那段下限后来在抽公共函数时被弄丢过一次，症状复现时容易误判成「两分支又不一致了」。真正的机制是：
- `gbuffers_basic.fsh` 给模组纯色几何写进 gbuffer 的法线是 **`const vec3 normal = vec3(0,1,0)`**，与描边自身朝向无关。
- 于是 `shade_flat_overlay` 里 `NoV = dot(normal, -direction_world)`：**一平视地平线就 NoV→0，GGX specular 整项塌掉**，描边只剩漫反射 → 某个仰俯角区间集体变淡（跟背景是不是天空无关，只是贴亮天空时才看得出来）。
- 因此下限必须加在**天空分支的调用处**（地形分支传 `0.0`），否则会把贴地面那段一起抬亮，反而重新造成两段分叉。
- 常量定义在 `d4_deferred_shading.fsh` 内并用 `#ifndef` 保护，**不能放 settings.glsl**：pack 里有一批不在重打包清单内的旧文件（`gbuffers_hand.fsh`、`include/misc/hand_translucency.glsl` 等）仍依赖旧 settings 的 define，覆盖 settings 会让整条管线编译失败（`undefined variable HAND_TRANSLUCENT_THRESHOLD`）并被 Iris 直接关掉光影。

### 关键事实（诊断复用）
- **本包无 bloom 阈值**：`c5_c10_bloom_downsample.fsh` 只是对 HDR 场景色加权降采样，线性值越高喂进 bloom 越多，不存在「过阈值」判据。
- **`EDGE_HIGHLIGHT` 默认关**（`settings.glsl` 里 `//#define EDGE_HIGHLIGHT`），SSR（`ENVIRONMENT_REFLECTIONS`）仅 high/ultra 开 → 地面段「扎实」= `get_diffuse_lighting + get_specular_highlight`，天空段此前只补了 diffuse。SSR 依赖深度，不写深度拿不到，是唯一补不齐的残余项。
- 三个深度消费者各读哪张：d4 天空 / 延迟光照读 `combined_depth_tex`（无 LOD/DH 时 = **depthtex1**）；c1 回滚 `front_depth` 读 **depthtex0**、`back_depth` 读 depthtex1；`gbuffers_armor_glint` 写时自滤读 **depthtex0**。

### 结论
> **不写深度**（描边留在 d4 天空分支、阴影强制满 → 不黑）+ **在天空分支逐项对齐地形着色（diffuse + specular）+ 保色相亮度下限**，是同时满足「无黑边、无回归、各视角一致」的解。
> 若未来仍嫌「贴最亮雾白天空对比不够」，那已是**色相对比**问题（淡紫 vs 亮白），唯一稳的杠杆是**提高描边饱和度**，而非继续加亮度 / 写深度 / 上 mask。
> mask 原生路线（补层全量写深度 + 专用 mask → d4 地形分支对 mask 像素强制 shadow/ao=1、压 SSR → c1 对 mask 跳过回滚）在理论上能拿到含 SSR 的完整原生着色，但命门是「core 管线能否往干净 colortex 写 mask 并被 d4 回读」——正是本项目 MRT / 选 key 反复翻车的区域，须先做轻量探针再决定，勿直接全套接线。

---

## K. 玩家存在时轮廓整体消失（2026-10，用户已知悉，暂不修）

- **症状**（用户口述）：场景里有玩家时，物品/盔甲的附魔轮廓会消失。
- **状态**：**已知未修**，用户明确要求本轮只记录、不动代码。清理重构时**不得**顺手改描边的 order / 深度 / 时序相关逻辑，避免把这条 bug 的现场弄丢。
- **复现要点**：待补（需用户给出：开/关光影、第几人称、是本地玩家自己出现在镜头里还是远处有别的玩家、轮廓是整圈消失还是只剩一部分）。
- **排查方向（记录备查，勿直接照做）**：
  1. 先分清是「环没画」还是「环被更晚的东西盖掉」——环的不透明本体重绘/盔甲壳按到相机眼位的距离分窗（`OutlineOrdering` 那套距离窗口在本版已随快照回退删除，现在盔甲窗口是按 `EntityRenderState.x/y/z` 与相机实体位置算的 `rimWindowBase`）。
  2. 本机玩家的相机实体距离恒≈0 → 掉进最近（最高 order）窗口 → 它的重绘/壳会盖掉别处的环；这与历史 B7/B5 里「只有玩家会吞前面轮廓、普通实体不会」的症状同源，先核对是不是同一件事。
  3. 再核对 `c1_blend_layers` 的描边保护判据（material 198..202）是否仍部署生效。

---

## J. 开光影「线条闪烁」：背景着色分叉 + TAA 历史错位（2026-10）

关光影/GUI 一直正常，只有开光影时手持与展示物品的描边细线在某些视角闪烁。两个独立机制叠加，必须同时修。

### J1. 着色分叉：同一圈线「贴天亮、贴地暗」
- **根因**：环不写深度，`d4_deferred_shading` 按 `depth==1.0` 分叉——贴天空那段走天空分支（`shadows/ao/cloud` 强制 1 + `OUTLINE_SKY_MIN_LUMA 1.2` 下限），压在地形/实体上的那段走地形分支，被**背景的** AO（colortex6 半分辨率上采样）/ `get_filtered_shadows`+`SHADOW_SSRT` / `get_cloud_shadows` / `common_fog` / clouds-in-front 逐像素调制，且没有亮度下限。背景一变，环的亮度就跟着变 → 看起来在闪。
- **修法**：给环像素一个「不可能的打包光照」当标记，在 d4 里**提到深度分叉之前**统一接管，两条路走同一个 `shade_ring()`（diffuse+specular、`shadows/ao/cloud` 强制 1、不吃雾/背景 AO/SSRT，末尾保留保色相 luma 下限）。

### J2. TAA：环的历史色根本不是环自己
- **根因**：`c4_taa_exposure` 的 `get_closest_fragment(depthtex0)` 读的是**背景**深度 → `velocity` / `hand` 全按背景算，`previous_uv` 处取到的历史色是背景；细线又没有内部像素可供邻域方差剪切参考，`alpha` 稍有波动整段线就忽明忽暗。更狠的是 `gbuffers_all_solid.vsh` 里 `clip_pos.xy += taa_offset * clip_pos.w * 0.66`：环只有 1 像素宽、走 alpha cutout，0.66px 的逐帧抖动会让同一段线在相邻帧里「画/不画」来回跳，掠射角（屏幕厚度 <1px）时最明显——这正是「一些视角」的来源。
- **修法**：① c4 对环像素强制 `alpha = 1.0`（不混历史）并把 `result.a` 写 1（否则下一帧 `pixel_age` 被 `offcenter_rejection` 削小又混进来）；② vsh 对环顶点把 `taa_offset` 乘 0（`taa_jitter = 0`），rasterize 位置逐帧固定。两者配套：只做①会得到跳像素的硬边线，只做②会留下错误历史的瞬时混合。

### J3. 标记怎么取（三处判据同源，别写反通道）
- `OutlineStyle.RING_MARK_LIGHT = 0xEC00F0`：packed light 的**低 16 位是 block、高 16 位是 sky**，所以实际是 **block 240 / sky 236**。
- **代码现状**：本版 Java 侧已无 `RING_MARK_LIGHT`，环一律走 `FULLBRIGHT_LIGHT`，光影侧也无 `is_ring_pixel` —— J 段保留为解法档案，要重新启用须 Java 与 d4/c4/vsh 三处同时恢复标记，缺一处即等于没修。
- **block 故意取 240**：命中 `gbuffers_all_solid.vsh` 里 `light_levels.x > 0.99 → material_mask = 40` 的实体规则，mask 40 在 `material.glsl` 里给 `emission = 0.6 × albedo`，环于是一律自发光，不随昼夜/洞穴变暗（与盔甲描边 `FULLBRIGHT_LIGHT` 同待遇）。
- **标记只能写在 sky 通道**：原版每通道只落 `k*16`（k=0..15），除以 240 是 `k/15`，8bit 打包后为 `{0,17,…,238,255}`；236 不是 16 的倍数，解出来是 250/251。而 240（=1.0）经过 `dither_8bit` 的 `-0.5/255` 偏移后会被 `pack_unorm_2x8` 的 `+0.5` 四舍五入抵消，恒解为 255 —— **第一版拿它当上界（`y < 0.998`）漏掉了约一半环像素，等于没修**，这是本轮唯一的实现翻车点。
- 判据统一写成 `sky ∈ (0.96, 0.998) && block > 0.9`，三份文件（d4 / c4 / vsh）必须一致。

### J4. 前提核对（换包或改配置后要重查）
- `colortex1Format = RGBA16`（不是 8bit）→ `pack_unorm_2x8` 的低字节不丢，标记可读；`colortex1` 每帧清零、`gbuffers_all_solid.fsh` 写 `gbuffer_data_0`。
- 本包 `settings.glsl` 里 `NORMAL_MAPPING` / `SPECULAR_MAPPING` / `DIRECTIONAL_LIGHTMAPS` 全关 → `adjusted_light_levels` 不被缩放，标记是「绝对」的。任一打开都要重新验证（那两个会乘上 <1 的系数，把 236 拉离判据区间）。
- 换光影包就必须重写这一套：`is_ring_pixel` 是本包私有约定，别的包只把环当普通全亮实体。

---

## L. 开光影第三人称「剑柄多出横向轮廓线 + 闪」：环也被推了近 0.02 格（2026-10）

- **症状**：bug1/bug2（重叠处近处轮廓被啃）修好后，开光影第三人称手持 3D 剑仍有残留：剑柄/护手一带多出几道**横向**轮廓线，并且随视角轻微闪烁；关光影完全干净。
- **根因（不是几何，是深度）**：
  1. 环的条带只沿 alpha 剪影**向外**胀 `thickness`、向内只吃进 `inset = 0.02`（`OutlineTracer.spanQuad`）；`OutlineGeometry.box` 又把盒的 z 钳到 `maxZ`，所以**环实际是一张薄片平面**，位置在“物品面 + thickness”。
  2. 于是环的像素几乎全在**本体剪影之外**，深度上只与背景/更远物体比较；而落在本体内部/背面的那些环带，本来是靠**本体写进深度缓冲的真实深度**剔掉的。
  3. 旧代码把**环和本体一起**推近 0.02 格。0.02 格 = 物品自身厚度（1/16 格）的**三分之一**，足以把上述本该被剔掉的环带整体顶到前面；它们投影到正面就是剑柄/护手处的横向线条。且只超前那么一点，恰好落在 Photon TAA 深度抖动量级上 → 逐帧忽隐忽现。
  4. 反证：盔甲件 / 特殊模型（`hasBodyCover == false`）在开光影下**从来不加偏置**，它们的环一直是稳的。
- **修法**：`OutlineDeferred.drawListOrdered` 把 `pushDepthBiasToCamera/popDepthBias` **只包住 `drawItem`**，环永远不推。环的深度处境于是与关光影逐像素相同。
- **连坐清理**：既然环不再被推，“按面法线是否背对相机剔环带”（`OutlineGeometry.bandNormalToView` + `BACK_BAND_CULL_EPS` + `OutlineHullBuilder.isPerFaceHulls`）这条补偿措施全部删除——它的判据在掠射时 z 贴 0 逐帧翻转，本身就是第二个闪烁源。现在开关光影画的是**同一份几何、同一条管线、同一个深度判据**，这是「保持与关光影一模一样」的唯一可持续写法。
- **教训**：给“为了盖住抖动”的几何偏置圈定作用范围时，必须先确认它只作用在**自己写的像素**上。环不写深度、像素又几乎全在剪影之外，推它只会伤害别的几何；深度偏置只应给“与已存深度完全共面”的那一层（这里是本体重绘）。
- **后续**：本条只解决了“环被推近”。内侧那部分环带的稳定性另有一个独立机制，见 M 段。

---

## M. 内侧环带闪烁的真正根因在光影侧：Photon 的 TAA 顶点抖动让深度/剪影每帧平移（2026-10）

> **状态：模组侧改动已全部回退**（`OutlineSilhouette` 的 `PLATE_FORWARD` 与“两边都推偏置”两项均已撤销）。那一版会改掉关光影本已正常的轮廓贴边，不能走。

- **症状**：关光影完全正常且稳定；开光影后，压在物品本体上的那部分轮廓（剑柄的 1 像素横纹、阶梯斜边）**逐帧在“出现/被本体盖住”之间跳**，看起来在闪。
- **根因（纯光影侧，实测代码位置）**：
  1. `shaders.properties:410-412`：Photon 用 R2 序列生成每帧的 `jitter_x/jitter_y ∈ [-1,1]`，并令 `taa_offset = jitter / viewWidth`。
  2. `program/gbuffers_all_solid.vsh:180-182`（TAA 原生路径）：`clip_pos.xy += taa_offset * clip_pos.w * 0.66`。即**每帧把整批 gbuffer 几何（含深度与剪影）横向平移最多 ±0.33 像素**，再由 `c4` 的 TAA 平均回去——这就是 TAA 亚像素超采样的来源。
  3. 模组的描边环不走 gbuffer：它挂在**整条 Photon 链之后**（`Matrix4fStack.popMatrix` 之后）用普通投影直接画进主缓冲，**拿不到这份 jitter**。
  4. 于是：环的外沿在背景上（背景深度远得多）→ 永远通过，不闪；而环压在**本体不透明纹素**上的那一圈，是与一个“每帧平移 ±0.33 像素的剪影/深度”比深度——1 像素宽的横纹因此逐帧翻转。**这正是“只有内侧会闪、只有开光影会闪”的全部原因。**
- **为什么不能在模组侧补**：环是链后叠层，拿不到 `taa_offset`（Iris 只把它喂给光影程序，不喂 vanilla core 程序）。模组侧只能靠“撞几何/推深度”去躲，而 L/M 已证那会把轮廓改坏。
- **光影侧可选方案**：
  1. **取消 gbuffer 顶点抖动**（`gbuffers_all_solid/translucent/dh_*` 里把 `taa_offset` 项乘 0）：深度与剪影逐帧固定 → 描边与本体重合像素级对齐，永不闪。代价：TAA 退化为纯时域降噪，亚像素抗锯齿消失（可用 FXAA 补边）。
  2. **加一个描边稳定开关**（默认关）：只在装了描边模组时手动关抖动。
  3. 保留现状：接受内侧细横纹的闪烁。
- **最终修法（已实施，模组侧一个几何值）**：`OutlineSilhouette.BASE_HALF_DEPTH` 0.26 → **0.5**，并把 `thickness` 从 z 里去掉 → 薄片 z ∈ [7.5, 8.5] 与本体自身板厚完全重合，`box()` 钳出的 maxZ 正好落在本体前表面上。于是条带内沿（`inset = 0.02` 纹素）与本体剪影在**同一条投影线**上，本体（后画、`GEQUAL` 等值即过）必然盖住 → 那圈 ~0.7px 的缝从几何上消失，TAA 怎么抖都没有东西可露。外圈宽度由平面内的 `thickness` 定、与 z 无关，外观不变。
- **为什么不选“取消 TAA 抖动”**：它只能让缝**停下**、不能让缝**消失**，而且会把自己光影包的亚像素抗锯齿一起废掉。
- **验证手段（零改动）**：在光影选项里把 `TAA` 关掉（`screen.post`）——`#ifdef TAA` 不成立 → 顶点不再抖动 → 若闪烁立即消失，根因确认。

---

## N. 描边几何重构：只在剪影外生成一圈（2026-10）

> M 段“把薄片拉回共面”之后仍会闪 —— 说明问题不在“挪多少”，而在**结构**。

- **真正的结构性根因**：旧实现会在**剪影内部**生成几何。具体三处：① `OutlineTracer.trace` 对任何“实心↔空”相邻都出条，贴图里被包住的透明洞/缝会被描一圈内线；② 非平面物品逐面出条，背面与**四个侧面**各自一套；③ `OutlineGeometry.box()` 把每个 hull 的六个面沿 z 钳到同一平面，侧面的条带被抹平后正好投影到正面轮廓**内侧**。这些内侧条带只能靠随后重绘的本体遮住，而它们与本体几乎共面 —— 一旦已存深度逐帧抖动（Photon TAA 每帧把 gbuffer 几何横移亚像素），“遮住/露出”就逐帧翻转 → 内侧线条闪。
- **重构（模组侧）**：
  1. `OutlineHullBuilder.buildFromQuads` 不再分平面/逐面两条路：所有面沿 z 投影到物品本地 XY 求**并集剪影**（逐格判“格心是否落在某个面不透明的纹素上”；`\|n.z\| < 0.35` 的侧面不参与），再 `OutlineTracer.traceOuter` **只追外轮廓**（排除被包住的洞）。
  2. 删除逐面路径（`addFace`/`addShell`/`prismCorners`/`shellCorners`/`isFlat`/`FLAT_SLAB_*`）与 `OutlineSilhouette` 的像素剪影算法（`build`/`compute`/`densityFactor`/`BASE_HALF_DEPTH`/自带缓存）——`OutlineSilhouette` 只剩 `Quad` + `toHulls`。
  3. 薄片 z 取整件物品的 `[minZ, maxZ]`，`box()` 钳到 maxZ → 平面物品正好落在 z=8.5 的贴图前表面（与本体共面）；内侧只剩 `inset = 0.02` 纹素的压边，由本体重绘盖住。
- **新不变量**：**剪影内部零条带**。内侧没有任何东西可露，所以闪烁与光影的亚像素平移**彻底解耦**；外圈只与背景/更远物体比深度，开关光影逐像素一致。
- **为何光影侧不需要改**：环不走 Photon 任何 program（用 vanilla `core/position_color`，Iris 不接管），且在整条链之后直接写主缓冲 —— 重构后光影侧**零配合**，这就是“不冲突”的定义。
- **遗留可清项（与本 bug 无关，需重打包才生效，单列后续）**：`photon_work/shaders/program/gbuffers_basic.fsh` 无条件给所有非 line 绘制写保留材质号 200。
  > **此条结论已作废，见 O 段**：实测真实部署的 `photon_v1.4.zip` 里 `shaders/settings.glsl` **确实有** `#define ENCHANTMENT_OUTLINE`，所以 d4/c4 的对应分支一直是活代码。N 段的判断依据是 `photon_work/shaders/settings.glsl`（旧世代副本）而不是包内那份。
- **代价/边界**：3D 模型的描边从“逐面”变成“整体剪影外圈”（这正是想要的干净观感）；盾牌/三叉戟的手写环不受影响；盔甲走 `ArmorModelThickener`，未改动。
- **待验**：① 剑柄/剑刃内不应再有内线；② 开光影缓慢转视角不闪；③ 关光影形状与粗细不变（尤其阶梯斜边）；④ GUI 图标、展示框、掉落物、盔甲回归。
- **落地状态（2026-11，本次终盘）**：本段当年只写了方案、代码未落地（`buildFromQuads` 仍分流平面/逐面、`addFace`/`addShell`/`prismCorners`/`shellCorners`/`isFlat` 全在）。本次以**保守版**落地：平面件（`isFlat`）保持 `OutlineSilhouette` 像素剪影基线（Q1 已实证稳定），3D 件新走 `OutlineHullBuilder.computeUnion`（|n.z|≥0.35 的面沿 z 投影到本地 XY 求并集 + `traceOuter` + z 取 `[minZ, maxZ]` 由 `box()` 钳到 maxZ），逐面路径降级为兜底（并集不可用时）。Q1 的环推偏置此前依赖“剪影内部零条带”这一前提，现在前提成立。
- **否决回退（2026-11-05，终局）**：并集剪影路径**已整体移除**，3D 件恢复逐面描边。实测触发场景：材质包（Actually 3D Stuff）把原版平面物品 3D 化，模型包围盒大于 16 单位时单张全局投影网格上一格远大于一个贴图文素，剪影被量化成粗台阶大色块，轮廓变成块状糊边（用户截图实锤）；加密网格档位（16~256 自适应）实测仍是块状，无法逐面贴合真实剪影。**结论：单张全局投影网格天然达不到逐面纹素精度，“剪影内部零条带”这一前提对材质包 3D 大模型不成立**；Q1 掠射角闪的取舍让位于轮廓流畅度（逐面路径的纹素精度描边为参考版实证过的正常观感）。`computeUnion`/`unionSolid`/`xyPrismCorners`/`Projected`/`UNION_MIN_ABS_NZ` 已删，`Model3DCompat` 兼容类已删；`traceOuter` 仍由 `ArmorModelThickener` 使用，保留。

---

## O. 重构：把场景内描边环从“链尾叠加层”搬进 G-buffer（2026-10）

> L / M / N 三段都在回答“怎样把链尾那层环挪得刚好不闪”。O 段不再挪它：**环不再是叠加层**。

- **为什么前面所有小改都没用**：环一直被画在**整条 Photon 链之后**（关光影 `execute` 后 / 开光影 `popMatrix` 后）当一层叠加。而它要对脊的本体剪影已经被做过三件环没参与的事：① 顶点被 TAA 逐帧亚像素抖动；② 深度被 `c4` 时域平均；③ 颜色被 d4 延迟着色 + bloom + ACES 重新计算。任何“把环的几何/深度挪一点点”的调参都是在和一个**每帧都在变**的参考系对脊 —— 所以结论只能是稳定不下来，而“环不写深度”又使环内部带与水/玻璃/粒子层的遮挡完全看绘制顺序。
- **结构性修法（模组侧）**：世界物品的环改为**在 `submitItem` 提交点内联写进 G-buffer**：
  1. `OutlineHullRenderTypes.outline()`：新管线 `enchantment_outline:pipeline/outline`，`position_color` + `BlendFunction.TRANSLUCENT` + `DepthStencilState(GREATER_THAN_OR_EQUAL, **writeDepth = true**)`，并 `IrisCompat.assignPipeline(OUTLINE_PIPELINE, "BASIC_COLOR")`。
  2. `SubmitNodeCollectionMixin` 的世界分支：`OutlineGeometry.submitHulls(collector, ..., outline())`；`LayerRenderStateMixin` 的特殊模型/第三人称分支同样一律 `outline()`（不再按光影开关分叉）。
  3. 于是环和本体处在**同一条顶点变换、同一条 TAA 链、同一份深度真相**里：谁盖谁由两者自己写进深度缓冲的值决定，不再靠“谁后画”。TAA 抖动时两者一起抖，相对位置每帧不变 → 时域平均后仍是一条稳定、贴合本体的环。
- **链尾只剩本体满亮重绘**（`OutlineDeferred.captureBody`）：它只影响本体亮度与流光，不参与环的可见性。画家排序（`SORTED`/`FAR_TO_NEAR`/`ordered`）、逐条“环→本体”交错、`drawHull`/`emitHulls` 的世界分支全部删除——那些都是在补“环不写深度”的洞。
- **光影侧撤掉三处为“无深度环”服务的 hack**（全部随 `repack_photon.ps1` 重打包）:
  1. `gbuffers_basic.vsh`：恢复标准 `clip_pos.xy += taa_offset * clip_pos.w * 0.66`（原来这个 program 被改成完全不抖）。
  2. `gbuffers_all_translucent.vsh`：删掉 `#ifndef PROGRAM_GBUFFERS_TEXTURED` 的 item 通道豁免（原来物品本体不抖、环抖 —— 两头都不对齐）。
  3. `c4_taa_exposure.fsh`：删掉 `isOutlineTaa → alpha = 1.0 / result.a = 1.0`。环现在写自己的深度，`get_closest_fragment` 取到的就是环自己的深度，velocity/历史天然正确；再强制“只用当前帧”反而会变成“当前帧硬边 vs 周围已平均过的像素”的新一层翻转。
  4. `d4_deferred_shading.fsh`：删掉天空分支里“`depth == 1.0` 且 `colortex1` 非零即描边”的启发式（环写了深度，永远不会落在天空分支），描边只剩 `material_mask ∈ [198, 202] → albedo × OUTLINE_EMISSIVE_INTENSITY` 一条路径。
   > **此条已作废，见 P 段（2026-11）**：Java 侧回退到不写深度架构后，天空分支启发式必须恢复，否则贴天空的描边段被 draw_sky 覆盖消失。
- **沿用而非新造协议**：Photon 的材质号 200 契约（`gbuffers_basic.fsh` 写 / d4 自发光 / c1 半透明保护）已经存在且是活的，所以环进 G-buffer 不需要新增任何跨模块约定 —— 这就是“不与模组和光影冲突”的具体含义。
- **保留边界**：① GUI 图标仍用 `hull()`（不写深度、独立界面通道）；② 第一人称手持仍走链前重放（`captureHand`/`finishHandAfterItem`，`shaderColor()`），因为手部投影与 Iris 独立手部 pass 限制，本轮不动；③ 盔甲走 `ArmorModelThickener`，未改动。
- **新增风险点（已知并接受）**：环现在写深度且 z 钳在 `maxZ`，会写入自己那片条带的深度。它只会比背景更近，所以在水/玻璃/粒子之前画时可能剔掉同像素的半透明层（环本身就在物品剪影外 1~2px，发生概率极低）。
- **待验**：① 开光影第三人称缓慢转视角，剑柄内侧不再闪烁且无多余横线；② 关光影轮廓形状/粗细/亮度与改前一致；③ 开光影环亮度与关光影接近（d4 自发光 ×4）；④ GUI/展示框/掉落/第一人称/盔甲回归。

---

## P. 天空分支描边重建补丁恢复（2026-11）

- **症状**（两条同时报）：
  1. 开光影，穿戴附魔盔甲的轮廓与**天空重叠的那段完全消失**（贴地形段正常）；
  2. 开光影，第一人称手持附魔物品的轮廓仍在但**整圈变淡**。
- **根因（两侧错位）**：Java 侧已回退到 O 段之前的架构（盔甲壳与第一人称环均不写深度、开光影时不提交深度补层，见 `ArmorOutlineRenderer` 的“状态①”注释，其明确依赖“d4 天空分支重建描边着色”）；但部署的 d4 仍是 O 段重构后的状态——O 段第 4 条删掉了天空分支描边启发式（当时理由“环写了深度、永远不会落在天空分支”成立，但该架构已随回退消失）。于是贴天空的描边像素 depth==1.0 → d4 天空分支 draw_sky 直接覆盖 → 盔甲环天空段消失（bug 1）；第一人称环贴天空段被天空色替换、只剩贴手段 → 整圈观感变淡（bug 2）。
- **修复**：恢复 d4 天空分支描边重建（B1/I 配方）：
  1. 判据 `depth==1.0 && gbuffer_data_0.z >= 1e-4`（真空天空 colortex1 每帧清零、法线为 0；实际几何的法线编码后恒非零）。
  2. 材质号 198..202（第一人称环，gbuffers_basic 写 200）→ 与地形分支**完全相同的自发光路径**（`albedo × OUTLINE_EMISSIVE_INTENSITY` + `OUTLINE_EMISSIVE_MIN_LUMA` 下限）→ 贴天空段与贴手段观感一致。
  3. 其它真实材质（盔甲壳，ENTITIES_CUTOUT）→ `material_from` + `get_diffuse_lighting`（shadows/ao/cloud_shadows 强制满、bent_normal=normal、ambient_sss/sss_depth=0）+ `get_specular_highlight × light_color` + `OUTLINE_SKY_MIN_LUMA`(1.2) 保色相下限（只加在此调用点，I-补）。
  4. 重建后必须 `return`（否则下一行 draw_sky 覆盖重建结果）；常量 `#ifndef` 就地定义，不动 settings.glsl。
- **教训**：O 段“光影侧撤 hack”与 Java 侧“回退到不写深度架构”是**绑定对**——任何一侧单独变、另一侧不跟上，就复现本类“贴天空段消失/变淡”。判据 `colortex1.z >= 1e-4` 依赖真空天空清零约定，换包/改 colortex1 清零行为前须重查。

---

## Q. 发光展示框环掠射角闪烁 + 展示框盔甲观感 + 盾/三叉戟样式统一（2026-11）

用户一条报三个问题：① 开光影时附魔物品在发光展示框里**描边环闪烁**（特定视角角度、只有附魔物品）；② 盔甲在展示框的效果要和工具一样；③ 盾牌和三叉戟的轮廓样式要和其他工具一样。全部纯 Java 侧修复，光影包不动。

### Q1. 发光展示框环掠射角闪烁：链尾环不推偏置，压在 TAA 抖动的剪影上

- **根因链**：GlowItemFrame 的物品以 `packedLight=15728880`（FULL_BRIGHT）提交（`ItemFrameRenderer.getLightCoords(isGlowFrame, 15728880, lightCoords)` 字节码实锤）→ 命中 Photon `gbuffers_all_solid.vsh` 的实体规则 `light_levels.x > 0.99 → material_mask = 40` → `material.glsl` mask 40 = emission 0.6×albedo → 本体 HDR 高亮。但**环闪的机制与 emission 无关**：环在链尾重放、不写深度，掠射角下 1px 环带整条压在本体剪影上，而剪影随 TAA 顶点抖动每帧平移 ±0.33px → 环像素的深度测试逐帧「画/不画」翻转（J2/M 段机制的展示框版）。「只有附魔物品闪」是因为未附魔物品根本不描边、没有环。
- **修复**：`OutlineDeferred.drawListOrdered` 开光影时把 `pushDepthBiasToCamera` 从只包本体扩为**包住环+本体**：环 0.02 前移后对本体深度恒过，剪影平移不再改变测试结果。L 段「环不推」的顾虑（内侧带被顶前成剑柄横线）随 N 段「剪影内部零条带」一起消失；剪影内的环带由随后不透明本体重绘盖掉；盾/三叉戟环的 z 在面后 1~2 格，0.02 推不动、内沿仍被本体真深度剔，观感均不变。
- **待验**：发光展示框里附魔物品掠射角缓慢转视角，环不再闪；第三人称手持/普通展示框回归。

### Q2. 展示框盔甲效果与工具一致：多层重绘保 trim、环只画一次

- **根因**：`OutlineDeferred.drawItem` 对盔甲件整体 return（跳过本体重绘+自绘 glint），展示框盔甲只有环+原版暗本体。
- **修复**：仅展示框（`ItemDisplayContext.FIXED`）取消跳过——26.2 盔甲是基础层+trim 层两条 capture 记录（`ItemStackRenderState.submit` 逐层调 `LayerRenderState.submit` → 逐层 `submitItem`，每层独立 foilType/tintLayers），逐层重绘后 trim 仍盖在基础层上、锻造纹饰不丢；glint 只由基础层（foilType=GLINT）补画一次。同层判据 = 同 holder + `ItemStack.matches` + itemPose 平移分量逐位相同（独立掉落物位置不同不会误判），后续层跳过画环避免半透明叠加变深。手持/掉落盔甲保持现状（原版渲染不重绘）。
- **待验**：展示框盔甲本体满亮、trim/流光与工具同观感；手持/掉落盔甲无回归。

### Q3. 盾/三叉戟轮廓样式统一：开光影改走 capture 链尾 + 厚度补偿

- **根因**：`LayerRenderStateMixin` 对特殊模型开光影时内联 `shaderColor` 进 gbuffer → 环被 d4 打光（自发光×4）+bloom 泛光，与普通工具（链尾顶点色、不泛光）观感不一致；厚度还用单参 `thicknessPixels(stack)`、缺 `DisplayScale.factor()` 缩放补偿。
- **修复**：世界/展示框/第三人称一律 `OutlineDeferred.capture` 帧末重放（开关光影同路径），厚度统一为 `thicknessPixels(Feature.HELD, stack) × DisplayScale.factor()`（DisplayScale 由 `ItemTransform.apply` 写入，特殊模型同样走 `applyTransform`）；第一人称手部保持内联 shaderColor（与普通工具第一人称旧方案一致）。
- **待验**：盾/三叉戟展示框与第三人称的环粗细/亮度/无泛光与普通工具一致。

---

## R. 冲突点归因与结构性终结（2026-11，终盘）

> 用户指出：一直在“破坏附魔轮廓”与“修闪烁”之间循环。本段把循环链拆开，逐个裁决，并记录被否决的方案以免重蹈。

### R1. 循环链条（历史怎么走到今天）

`B1 天空段消失（不写深度+d4 重建）→ B3/B4 黑边不可能三角 → B5 本地玩家吞环（c1 整像素替换）→ B7 c1 材质 200 保护 → O 环进 G-buffer（被否决回退）→ P 天空分支恢复 → J2 c4 TAA 豁免（随 O 回退消失）→ Q1 环+本体推偏置`。

每步都在修上一个症状，而每步都动了同一个变量：**环画在哪、写不写深度、进不进 G-buffer**。该变量同时决定四个互斥性质：①不闪需要与本体同一抖动参考系；②干净线条需要绕过 d4/bloom/ACES；③不被吞需要最后画或写材质号进 gbuffer；④贴天空不消失需要不写深度 + d4 天空分支重建。**循环是结构性互斥，不是修不好。**

### R2. 已裁决的冲突点

1. **L↔Q1（环推偏置 vs 环永不推）**：Q1 把偏置扩为包住环+本体，理由是“N 段剪影内部零条带后无内带可顶前”——但 N 段方案从未落地，于是 3D 件（剑）的逐面条带仍会被顶前成 L 段横线。**曾终结为 N 段保守版落地（见 N 段“落地状态”）；该终结已被推翻（2026-11-05，见 N 段“否决回退”）：并集剪影因材质包 3D 模型块状糊边被整体移除，前提不再成立，L 段横线风险回到逐面路径基线（与参考版行为一致，实测可接受）。**
2. **B5/K（本地玩家吞环/玩家在场轮廓消失）**：机制链——O 段时代环在 gbuffer、被 c1 的 `background×(1-a)+translucent` 整像素替换吞掉；O 段回退后链尾环画在一切之后、谁也无从吞；盔甲壳在 colortex13、alpha=1 覆盖写、`LATE_RIM_ORDER` 远晚于玩家皮肤/披风层 → 后画即赢。**c1 的材质 200 保护并非半死代码：它当前唯一且有效的服务对象是第一人称环**（gbuffers_basic 写 colortex1 材质 200、被手部半透明层覆盖时靠它兜底）。K 段复现条件仍未补齐；若仍复现，优先核对壳/本体重画窗口与 c1 保护部署状态，不要动 order/深度/时序。
3. **d4 双世代并存**：地形分支材质 200（O 遗留，serves depth≠1）与天空分支 isOutlinePixel+材质 200（P 恢复，serves depth==1）实际是**服务于第一人称环的互补对**，不是冲突。天空分支的“其它真实材质重建”段（oFlatNormal 路径）是死代码（盔甲壳走 ENTITIES_CUTOUT→gbuffers_textured 写 colortex13，**不写 colortex1**，d4 看不到它）——保留无害，勿依赖。c4 缺失 J2：链尾环不进 TAA 无需 J2；第一人称环贴手时 velocity 随手、历史对齐。

### R3. 被否决的“完美统一”方案（勿重蹈）

曾想把盔甲壳改造为“写 colortex1 材质 200”（与第一人称环完全同构 → d4/c1 全套设施生效）。否决原因：壳必须走 `ENTITIES_CUTOUT`（D1/D2 的教训，且抠环依赖壳先画、本体重画后画的实体通道内 order），而该通道对应 `gbuffers_textured`，它是**多用途 program**（世界实体 cutout、树叶、本体重画、纹饰、壳共用）；给它新增 colortex1 输出后，普通实体 cutout 未赋值的输出会以覆盖写污染背景 gbuffer（树叶变实心/空洞），blend 无法按像素区分壳与普通实体。壳保持 colortex13 现状（alpha=1 覆盖 + order 最后画），不开新光影协议。

---

## S. 开光影终局链：深度补层 ↔ 附魔流光 ↔ rim 重叠（2026-11；S4 的“一律提交”终版被 S5 推翻，以 S5 为准）

> 本轮四个症状共享同一个底层变量：**rim 深度补层写不写、写在哪**。它同时被三个消费者依赖——
> c1 的流光遮挡复核（colortex16）、c1 的半透明幕描边保护（B7，material 198..202 + back==front）、
> 盔甲窗口与工具窗口的画家顺序。按发现顺序记录，防止再拆东补西。

### S1. 开光影：穿戴盔甲流光整片消失 + 三叉戟/盾牌流光片状（补层污染复核）
- **症状**：开光影（Photon）时，穿附魔盔甲本体流光全无；手持附魔三叉戟/盾牌的流光一片一片不连续。关光影一切正常。上一代 jar（参考版 enchantment_outline-1.0.0）同样环境流光流畅——对比是最高效的诊断。
- **根因**：盔甲/工具的深度补层复用**外胀色壳几何**（壳面朝眼睛胀了 offset/DEPTH_EXTENT）且无条件提交 → 补层把比本体表面更近的壳面写进 depthtex0 最终前表面；`c1_blend_layers` 对 colortex16 流光记录做遮挡复核 `glint_is_occluded(glint.a=1-记录深度, front_1mz=1-前表面深度)`，本体表面那笔流光被判成被前表面盖住而丢弃。盔甲 FILL 壳盖全身→整片消失；工具 OUTER 只盖边缘细条→逐片误判=一片一片。参考版在补层处有 `if (!IrisCompat.isShaderPackInUse())` 门槛，我们缺了它（fc 逐字节对比定位）。
- **解决方案（阶段一，后被 S3 细化）**：开光影不提交补层。
- **教训**：「开光影才有、关光影全无」的流光异常，先查哪层辅助几何污染了 depthtex0 最终前表面；与参考 jar 做源码级 fc 对比能直接揪出差异点。

### S2. 三叉戟/盾牌描边与玩家自己盔甲重叠处消失（第三人称）
- **症状**：S1 修复后新报：手持附魔三叉戟/盾牌，描边环扫过身上附魔盔甲时，重叠段轮廓消失；与别的实体重叠正常。
- **根因**：工具晚窗口基址固定 9124657（=LATE_RIM_ORDER，等价“最远盔甲档”），而盔甲窗口按实体到相机距离往上加档（最高 9124657+250×5+3=9125910）——玩家自己的甲几乎总是近距高桶，其**不透明本体重绘**永远排在工具壳之后，把描边壳（不写深度）盖掉。静态基址与分桶窗口混用时，固定方永远输给“近处高桶”。
- **解决方案**：`SpecialModelOutlineRenderer.RIM_BASE_ORDER` 9124657 → **9125912**（所有盔甲窗口+窗口间隙之上；深度层随之到 +2000）。谁遮谁改由深度测试（GTOE）判定：工具在前→描边画在盔甲重绘之后不消失；盔甲在前→工具壳/重绘/流光被已有近深度剪剔。无需拿持有者实体做分桶（mixin 的 submit 参数里没有实体形参，静态提档对任意距离都成立）。
- **教训**：分桶 order 体系里插入固定窗口，必须落在**桶值域之外**，否则近处桶永远压制它。

### S3. S1 门槛的代价：rim 与玩家身体重叠处「变透」
- **症状**：流光恢复后新报：开光影第三人称，工具描边环扫过自己身体时像半透明，皮肤“糊”进环里。
- **根因**：Iris 下本地玩家皮肤走**半透明层**（colortex13），c1 用 `background*(1-a)+rgb` 合成；B7 的描边保护生效前提是 `back_depth==front_depth`，而 S1 把补层门槛掉后 rim 像素在深度缓冲里是空的 → 皮肤层永远“更近” → 保护失效、逐像素糊色。**补层是 B7 保护的前提条件，两者不能拆开。对齐参考版的门槛写法本身不完备：参考版没配合这套 colortex16 复核使用过。**
- **解决方案（阶段一）**：补层恢复**开关光影一律提交**，但改用 `recessDepth=true` 的「贴平」变体（`barCube` z∈[-0.01,0]，前壁贴本体表面平面）：理论上本体像素与本体等深、GEQUAL 写回同值，不影响复核；rim 光晕像素照常写近似平面、保护归位。
- **教训**：辅助深度层有多个消费者，为其中一个消费者“整层不提交”必弄坏另一个；先盘点“谁依赖这层的深度”再决定提交策略。

### S4. S3 后流光片状复发：贴平输给 1-ulp 顶点噪声（终版配方）
- **症状**：贴平版上线后，开光影**近相机**处盔甲/工具流光又片状丢失，远处正常。
- **根因**：「等深写回同值」在浮点上不可靠——补层薄盒顶点是 `origin+edgeU·u+edgeV·v` 重组合成的，与原版四顶点存在 1-ulp 舍入差，部分像素补层被判成**比本体更近**并写进 depthtex0；近相机处复核容差 `tol=max(ABS, 0.10·front_1mz)` 里 `front_1mz` 本身趋近 0，容差失效，那笔流光被误杀；远处 10% 相对容差吸收噪声。**“片状只出现在近处、远处正常”就是这类精度问题的签名。**
- **解决方案（终版，已落地 `ArmorModelThickener#barCube`）**：内缩薄片**整体退到本体表面平面之后**：z∈**[-0.02,-0.01]**（表面后 1/64~1/32 格）。在任何本体像素上补层必比已有本体深度远 → 被深度测试剪剔，复核根本看不到它——**从构造上消灭“补层垫成本体前表面”整类误判**（不再依赖“等深”这种精度敏感语义）；rim 光晕像素（本体足迹外、无本体深度）照常写入近似平面，天空轮廓救回（B1/P）、玩家皮肤隔挡（S3）、链尾重放遮挡全部保留。最终形态：**深度层开关光影一律提交，几何 recessDepth=true、z∈[-0.02,-0.01]**（盔甲 LATE_RIM_DEPTH_ORDER / 工具 DEPTH_MARK_ORDER）。
- **教训（补层三条硬约束，设计时须同时满足）**：① 永远不得比本体像素更近——“贴平”会输给顶点舍入，必须留 >ulp 的**退让量**，但也别退过头；② 必须在 rim 光晕像素写近似表面平面（B7 保护/天空救回的前提）；③ 必须排在一切颜色与本体重画之后（B3）。改 `barCube` 内缩区间后回归验证**两件套都要跑**：近相机流光无片状 + 玩家重叠无变透；只跑其一必返工。
- **连带结论**：B4 的“贴平 z=0”配方只解决了当时的回滚型黑边，本段把它补完；K 段“玩家在场吞轮廓”在开光影侧的最后一环（S3 皮肤糊色）至此闭合。

### S5. S4 “一律提交”被否决：开光影下流光片状、断在两面交接处（2026-11-06，深度层提交策略终版）
- **症状**：穿戴附魔盔甲（第三人称）与手持盾牌时，本体流光成片状、**断在甲片/盾板两面交接处**；开关光影都复现；关原版附魔无流光看不出，关附魔轮廓立即连续——矛头指向轮廓管线自身。决定性对照：参考 jar + 同一光影包**不断**。
- **根因（两层叠加，各自独立）**：
  1. **开光影断**：S4 把深度层改成“开关光影一律提交”，但参考 jar 字节码实锤它在补层前有 `if (!IrisCompat.isShaderPackInUse())` 门槛（fc/字节码对比是这类“两代 jar 行为分叉”问题的最快路径）。开光影时这层 GTOE+写深度插进光影自己的深度链，把两面交接像素的缓冲深度改写成壳平面那档；原版与补画的 glint 都是 **EQUAL（逐位相等）判据**，接缝从此对不上→成片断裂。S4 当时只回归了“复核误判”一家（colortex16），漏了第二个消费者：**EQUAL 流光的形状遮罩也吃这层的深度**。“片状只出现在两面交接处”就是 EQUAL 被第三方深度层插队的签名。
  2. **关光影断（盔甲补画自身）**：一次性探针（暂停原版那笔 glint、只留补画）实测断口依旧→补画自身被 EQUAL 剔。换用自绘遮罩管线（`ArmorGlintRenderTypes`：遮罩=本件 layer 贴图 alpha、同图同 UV 同阈值 0.1；深度 LESS_OR_EQUAL + vsh 恒前推 1/1000 块）。盾/三叉戟的补画（repaint 里 base+2）同源漏治，后补。
- **解决方案（已落地，终版）**：
  - 深度层提交策略推翻 S4 的“一律提交”：盔甲 `LATE_RIM_DEPTH_ORDER` 与工具 `DEPTH_MARK_ORDER` 的提交都包进 `if (!IrisCompat.isShaderPackInUse())`（ArmorOutlineRenderer / SpecialModelOutlineRenderer），与参考 jar 对齐；开光影下 rim 天地交界/皮肤糊色等问题的救法属于光影包侧（material 200 协议、TAA 保护，见 photon_work），不该靠这层硬写。
  - 补画流光管线按光影状态二选一（盔甲 submitArmorGlintOverBody、盾/三叉戟 repaint 的 base+2 同款）：**关光影**→自绘遮罩管线；**开光影**→原版 armorEntityGlint/entityGlint。原因：自绘管线未登记给 Iris（日志实锤 `Missing program enchantment_outline:pipeline/armor_glint in override list`），光影包不会用它的流光程序（colortex16 记录+复核）接管，直通屏幕缓冲绕开合成、断口复发。
  - 用户体验回归：开光影盔甲/盾/三叉戟流光全部修复；关光影盔甲修复，盾残留后补同药亦修复。
- **教训**：
  - 自定义 RenderPipeline 在 Iris 下必须 `IrisCompat.assignPipeline(管线, "ShaderKey")`，否则光影包不认它；忘登记的签名是日志 `Missing program … in override list` + “观感只在开光影时不对”。同类残留：`pipeline/hand_depth_mark`（链尾手部深度层，只 WARN 非致命）尚未处理，下次碰到手部观感先查它。
  - 决策记忆/文档里“已闭环的终版配方”也可能被新观察推翻：S4 的三硬约束漏了第四种消费者（EQUAL glint）；回归清单要按“这层深度被谁读”全量盘点，不能只跑发现时的那两家。
  - 深度判据三件套语义互斥，别混用：EQUAL（glint 遮罩，逐位相等，怕第三方插队/分 program）、GTOE（壳/补层，赢远处）、LESS_OR_EQUAL+前推（自绘遮罩流光，抗 ulp 噪声）。“流光片状断在交接处”在开光影侧查插队写深层，在关光影侧查 EQUAL 补画是否该换遮罩管线。
  - 探针要一次性、可整体还原（本例：注释原版一笔→三种结果各指向不同根因），避免纸面推演反复横跳；用户给出“旧 jar 不断”的对照样本时，优先逐字节对比两代产物而不是继续读当前源码。

---

*（本文件由问题排查记录整理而成；条目对应长期记忆库中的 `common_pitfalls_experience` / `development_practice_specification` / `important_decision_experience`，如与代码现状冲突以代码为准。）*
