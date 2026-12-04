# AgentPad Workspace · CK Studio.0.0.6 改动清单

基线：`b089a6d`（CK Studio.0.0.5）。本版全是 UI，不涉及技能判定逻辑。

- versionCode: `5` → `6`
- versionName: `CK Studio.0.0.5` → `CK Studio.0.0.6`

---

## 一、角色页对齐「自定义提示词」的视觉

参照 `PromptActivity`（SubPage + SectionLabel + AgentCard + GapCard）的设计语言重做。

| 位置 | 改前 | 改后 |
|---|---|---|
| 右上角新建 | 40dp 的 `Box` + `AColors.Surface` 背景（白底白块，几乎看不见） | 文字按钮「新建」，`AColors.Accent` + `SemiBold`，与提示词页完全一致 |
| 列表顶部 | 搜索框直接顶在列表上方，没有分区 | 新增 `SectionLabel("身份卡 · N")`，右侧灰字「点击卡片编辑」 |
| 卡片间距 | `LazyColumn(verticalArrangement = spacedBy(10.dp))` | `Arrangement.Top` + 每张卡 `padding(bottom = ADimens.GapCard)`，与提示词页同节奏 |
| 卡片头像 | 所有卡片统一 `IconBox(Psychology)`，千人一面 | 圆形首字头像：`name.take(1)`，`CircleShape` + `Violet` 14% 底，42dp |

```kotlin
// 首字头像
Box(
    Modifier.size(42.dp).clip(CircleShape)
        .background(AColors.Violet.copy(alpha = .14f)),
    contentAlignment = Alignment.Center,
) {
    Text(card.name.trim().take(1).ifBlank { "?" },
        fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AColors.Violet)
}
```

---

## 二、技能页：内置技能折叠成 3 个 + 左下角展开

新增状态：

```kotlin
var builtinExpanded by remember { mutableStateOf(false) }
```

列表渲染：

```kotlin
val builtinVisible = if (builtinExpanded) builtinFiltered else builtinFiltered.take(3)
items(builtinVisible, key = { "builtin:" + it.skillDir.absolutePath }) { s -> SkillCard(...) }
```

只显示前 3 个，**第 3 个卡片下方左对齐**一个胶囊按钮：

- 收起态：` ExpandMore ` + 「展开其余 N 个内置技能」
- 展开态：` ExpandLess ` + 「收起内置技能」

按钮样式：`Accent` 10% 底、圆角 10dp、图标 16dp + 文字 12sp。

用户技能组（「我的技能」）不受影响，始终全量展示。

---

## 三、会话抽屉底栏四个入口重做

原来：

```kotlin
Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(...)
    .padding(horizontal = 10.dp, vertical = 6.dp)) {
    Icon(icon, tint = AColors.InkSoft, size = 22.dp)
    Text(title, color = AColors.Muted, fontSize = 10.sp)
}
```

问题：白底上四个裸图标 + 小字，圆角裁切了但**没有背景**，点了也没有任何反馈 → 看着就是四个不受控的散件。

现在：

```kotlin
@Composable
private fun RowScope.DrawerFooterAction(icon, title, onClick) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f,
        spring(dampingRatio = 1f, stiffness = 320f), label = "footerScale")
    Column(
        Modifier.weight(1f).scale(scale)
            .clip(RoundedCornerShape(14.dp))
            .background(if (pressed) AColors.AccentSoft else AColors.SurfaceAlt)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, title, tint = AColors.Accent, size = 19.dp)
        Text(title, color = AColors.InkSoft, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
    }
}
```

变化：
- `RowScope` 扩展 + `weight(1f)` → 四个严格等宽，不再 `SpaceAround` 造成的疏密不均
- `SurfaceAlt` 底色 + 14dp 圆角 → 成为真正的「按钮」
- 按下 `scale 0.94` + 底色切到 `AccentSoft` → 有触感
- 图标改 `Accent` 色、文字改 `InkSoft` + Medium → 层次清楚
- Row 间距 `spacedBy(8.dp)`、外边距 `horizontal = 12.dp, vertical = 10.dp`

---

## 四、改动文件

| 文件 | 改动 |
|---|---|
| `CharactersActivity.kt` | trailing 文字按钮、SectionLabel 分区、GapCard 间距、首字圆形头像；新增 `CircleShape`/`Color` import |
| `SkillsActivity.kt` | `builtinExpanded` 状态、`builtinVisible` 截断、展开/收起胶囊按钮；新增 `ExpandLess`/`ExpandMore` import |
| `ui/SessionDrawer.kt` | footer Row 改等宽 + spacedBy；`DrawerFooterAction` 重写为 `RowScope` 胶囊按钮；新增 interaction / animation / scale import |
| `app/build.gradle.kts` | 版本 5 → 6 |

---

## 五、验证步骤

```bash
# 1. 安装
adb install -r AgentPad-CK-Studio.0.0.6.apk

# 2. 角色页
#    设置 → 角色
#    → 右上角是橙色文字「新建」
#    → 列表上方有「身份卡 · N」，右侧灰字「点击卡片编辑」
#    → 每张卡左侧是圆形首字头像（不同角色首字不同）
#    → 卡片间距均匀，不再挤在一起

# 3. 技能页
#    设置 → 技能
#    → 「内置技能 · N」下只有 3 个卡片
#    → 第 3 个卡片下方左侧有「展开其余 N 个内置技能」
#    → 点一下展开全部；再点「收起内置技能」恢复
#    → 「我的技能」组始终全量显示

# 4. 抽屉底栏
#    聊天页 → 左上角打开会话列表 → 拉到底
#    → 四个等宽胶囊（文件/论坛/相册/设置），有浅底色
#    → 按下时缩到 0.94 且底色变橙，松手回弹
```

---

## 六、边界条件

- **内置技能数量 ≤ 3 时**不显示展开按钮（`if (builtinFiltered.size > 3)`）。
- **搜索状态下的展开**：`builtinFiltered` 是过滤后的结果，展开按钮文案里的 N 也是过滤后的数量；清空搜索后回到全量。
- **首字头像取 `name.trim().take(1)`**，中文取首字、英文取首字母；名字为空时显示「?」。
- **`DrawerFooterAction` 现在是 `RowScope` 扩展**，只能用在 `Row`/`RowScope` 内；其他位置调用会编译失败（这是刻意的，保证等宽语义）。
- **角色编辑页（CharacterEditActivity）本来就是 SectionLabel + AgentCard 结构，本版未改**；如果编辑页也觉得丑，需要单独一轮。
- 本版不改变任何技能判定/注入逻辑，v0.0.5 的「自检」和「用户技能无条件注入」保持不变。