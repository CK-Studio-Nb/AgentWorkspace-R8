# AgentPad Workspace · CK Studio.0.0.7 改动清单

基线：`ec25c24`（CK Studio.0.0.6）。

**本版未构建 APK**，仅改源码。构建需另行指令。

- versionCode: `6` → `7`
- versionName: `CK Studio.0.0.6` → `CK Studio.0.0.7`

---

## 一、问题

v0.0.6 把会话抽屉底栏四个入口（文件 / 论坛 / 相册 / 设置）做成了「浅色块 + 19dp 图标 + 10.5sp 文字 + 9dp 内边距」的胶囊。

反馈：**太大、太重，和列表不是一个重量级**。

实测高度（`dp` 估算）：

```
改前 item  = padding 9×2 + icon 19 + gap 5 + text ≈13  = 55dp
改前 外层  = padding 10×2                              = 20dp
改前 合计  = 75dp
```

一条底栏占 75dp，比列表里一行会话（约 56dp）还高，视觉上压住了内容。

---

## 二、改法：轻量图标按钮

### 结构

```kotlin
Row(
    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    DrawerFooterAction(Icons.Outlined.FolderOpen, "文件") { utility("WORKSPACE") }
    DrawerFooterAction(Icons.Outlined.Forum, "论坛") { utility("FORUM") }
    DrawerFooterAction(Icons.Outlined.GridView, "相册") { /* ImageGalleryActivity */ }
    DrawerFooterAction(Icons.Outlined.Settings, "设置") { utility("SETTINGS") }
}
```

### 单项

```kotlin
Column(
    Modifier.weight(1f).scale(scale)
        .clip(RoundedCornerShape(ADimens.ChipRadius))          // 12dp，对齐全局 chip
        .background(if (pressed) AColors.AccentSoft else Color.Transparent)
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
        .padding(vertical = 6.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Icon(icon, contentDescription = title,
        tint = if (pressed) AColors.AccentDeep else AColors.InkSoft,
        modifier = Modifier.size(16.dp))
    Text(title,
        color = if (pressed) AColors.Accent else AColors.Muted,
        fontSize = 9.5.sp, fontWeight = FontWeight.Medium, lineHeight = 11.sp,
        modifier = Modifier.padding(top = 2.dp))
}
```

### 具体数值变化

| 参数 | 改前 | 改后 |
|---|---|---|
| 外层 padding | `h 12 / v 10` | `h 10 / v 4` |
| 项间距 | `8dp` | `4dp` |
| 项内 padding | `v 9` | `v 6` |
| 图标 | `19dp` / `Accent` | `16dp` / `InkSoft`（按下 `AccentDeep`） |
| 文字 | `10.5sp` / `InkSoft` | `9.5sp` / `Muted`（按下 `Accent`），`lineHeight 11sp` |
| 圆角 | `14dp`（自造） | `12dp`（`ADimens.ChipRadius`） |
| 底色 | 常驻 `SurfaceAlt` | **`Color.Transparent`**，只按下时 `AccentSoft` |
| 按压缩放 | `0.94` / `stiffness 320` | `0.96` / `stiffness 420`（更轻快，回弹更短） |

### 高度

```
改后 item  = 6×2 + 16 + 2 + ≈11 = 41dp
改后 外层  = 4×2                 = 8dp
改后 合计  = 49dp         （改前 75dp，约 -35%）
```

现在比一行会话（≈56dp）还矮，沉在底部不抢内容。

### 为什么去掉常驻底色

四个常驻色块在 300dp 宽的抽屉里等于四条并列的「卡片」，比列表项还显眼。
改成默认透明后：

- 视觉重量降到「次级导航」的量级，与列表形成主次关系；
- 按下瞬间浮出 `AccentSoft` + 图标文字变 `Accent`，反馈仍然明确；
- 抽屉整体从「底栏 + 内容」变成「内容 + 一条轻脚注」。

---

## 三、改动文件

| 文件 | 改动 |
|---|---|
| `ui/SessionDrawer.kt` | footer Row 间距/内边距收窄；`DrawerFooterAction` 改为轻量透明按钮；新增 `androidx.compose.ui.graphics.Color` import |
| `app/build.gradle.kts` | 版本 6 → 7 |

---

## 四、验证步骤（不构建，构建后按此验）

```bash
# 构建（需要明确指令后再执行）
gh workflow run "Build APK" --repo CK-Studio-Nb/AgentWorkspace-R8 --ref main

# 安装后
adb install -r AgentPad-CK-Studio.0.0.7.apk

# 抽屉底栏：聊天页 → 左上角会话列表 → 拉到底
#   ✓ 四个入口默认无底色，只有浅灰图标 + 小字
#   ✓ 整条底栏高度明显低于 v0.0.6，比一行会话还矮
#   ✓ 按住任一项：浮出浅橙底色、图标/文字变橙、整体轻微缩小
#   ✓ 松手回弹，无残留底色
```

---

## 五、边界条件

- `DrawerFooterAction` 仍是 `RowScope` 扩展（`weight(1f)` 保证四等宽），只能放在 `Row` 里。
- 圆角改用 `ADimens.ChipRadius`（12dp），与全局 chip 一致；以后再调圆角只需改这一个常量。
- `Color.Transparent` 在深色主题下也成立（不依赖具体背景色）。
- 文字 9.5sp 是刻意的小号次级标签；若嫌小，把它改成 10sp 即可，其余不变。
- 本版**未 push**，因此未触发任何云构建；仓库 `main` 仍停在 `ec25c24`（v0.0.6）。
---

# 第二轮（同版本，未构建）

## 一、底栏再改：四个独立按钮 → 一整条分段控件

上一轮改成「默认透明、按下浮色」的独立按钮后反馈仍是**散**：四个热区并排，彼此没有结构关系。

本轮改成**一个圆角容器 + 四等分 + 按下内嵌高亮**：

```kotlin
Box(
    Modifier.fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 6.dp)
        .clip(RoundedCornerShape(ADimens.ChipRadius))   // 12dp
        .background(AColors.SurfaceAlt),
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        DrawerFooterAction(Icons.Outlined.FolderOpen, "文件") { utility("WORKSPACE") }
        DrawerFooterAction(Icons.Outlined.Forum, "论坛") { utility("FORUM") }
        DrawerFooterAction(Icons.Outlined.GridView, "相册") { /* ImageGalleryActivity */ }
        DrawerFooterAction(Icons.Outlined.Settings, "设置") { utility("SETTINGS") }
    }
}
```

单项：

```kotlin
Column(
    Modifier.weight(1f)
        .padding(horizontal = 2.dp, vertical = 2.dp)     // 高亮块与容器边缘留呼吸
        .clip(RoundedCornerShape(9.dp))
        .background(if (pressed) AColors.Surface else Color.Transparent)
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
        .padding(vertical = 4.dp)
        .scale(scale),                                    // 0.97 / stiffness 500
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Icon(icon, title, tint = if (pressed) AColors.Accent else AColors.InkSoft,
        modifier = Modifier.size(15.dp))
    Text(title, color = if (pressed) AColors.Accent else AColors.Muted,
        fontSize = 9.sp, fontWeight = FontWeight.Medium, lineHeight = 10.sp,
        modifier = Modifier.padding(top = 1.dp))
}
```

| 参数 | 第一轮 | 第二轮 |
|---|---|---|
| 结构 | 四个透明按钮并排 | **一个容器 + 四等分** |
| 容器底色 | 无 | `SurfaceAlt` + 12dp 圆角 |
| 按下高亮 | `AccentSoft` 铺满项 | `Surface` 反相内嵌块（更干净） |
| 图标 | 16dp | 15dp |
| 文字 | 9.5sp | 9sp，`lineHeight 10sp` |
| 内边距 | 项 6dp | 项 4dp + 2dp 外边距 |
| 高度 | ≈49dp | ≈47dp |

## 二、角色页「我的人设」重做

**列表卡片**（原来：42dp 方块图标 + 两行啰嗦描述）

```kotlin
Box(Modifier.size(42.dp).clip(CircleShape)
        .background(AColors.Teal.copy(alpha = .14f))) {
    Icon(Icons.Outlined.PersonOutline, null, tint = AColors.Teal, size = 20.dp)
}
Column(weight(1f)) {
    Row { Text("我的人设"); if (hasPersona) Tag("已设置", Success, SuccessSoft)
                             else Tag("未设置", Faint, SurfaceAlt) }
    Text(if (未设置) "设定 AI 怎么称呼你、该了解你什么"
         else "称呼：${persona.name}", maxLines = 1)
}
Icon(Icons.Outlined.KeyboardArrowRight, tint = Faint, size = 18.dp)
```

- 方块 `IconBox` → **圆形底 + 图标**，与身份卡列表的圆形头像同一语言
- 加状态 `Tag`：已设置 / 未设置，一眼可见
- 副标题从「当前：未命名 · 点击修改」两句长文 → **单行**，信息密度降下来
- 右侧加 `KeyboardArrowRight`：明确「这一行可点」

**子页 PersonaPage**（原来：进页面直接两个输入框，和普通设置项没区别）

新增预览卡：

```kotlin
AgentCard(padding = 14.dp) {
    Row {
        Box(42dp CircleShape Teal 14%) { Text(name.take(1).ifBlank { "我" }, 17sp Bold Teal) }
        Column {
            Text(name.ifBlank { "还没设定称呼" })      // 空时用 Muted 色
            Text("AI 会用这个称呼叫你，并在对话里记住下面的设定")
        }
    }
}
Spacer(ADimens.GapCard)
SectionLabel("称呼") ...
SectionLabel("身份与设定") { Text("${desc.trim().length} 字", 11sp, Faint) }
```

## 三、改动文件（第二轮）

| 文件 | 改动 |
|---|---|
| `ui/SessionDrawer.kt` | footer 改为单容器分段控件；单项 15dp 图标 / 9sp 文字 / 4dp 内边距 / 按下 `Surface` 内嵌 |
| `CharactersActivity.kt` | 人设卡片圆形头像 + 状态 Tag + 右箭头 + 单行副标题；PersonaPage 加预览卡与字数统计；新增 `KeyboardArrowRight` import |
| `CHANGES-v0.0.7.md` | 追加本轮记录 |

版本号保持 `7`（尚未构建过，两轮改动合并成同一版）。

## 四、验证（构建后）

```bash
# 抽屉底栏
#   ✓ 四个入口在一条浅灰圆角容器里，内部等分
#   ✓ 按住某一项：该格浮出白底、图标/文字变橙
#   ✓ 整条高度低于 v0.0.6 明显一截

# 角色页 → 我的
#   ✓ 卡片左侧是圆形 Teal 底 + 人形图标（与上方角色卡的首字头像同构）
#   ✓ 「我的人设」右侧有「已设置 / 未设置」标签
#   ✓ 右侧有灰色箭头
#   ✓ 副标题只有一行

# 角色页 → 点「我的人设」
#   ✓ 顶部有预览卡（首字头像 + 称呼 + 说明）
#   ✓ 「身份与设定」右侧显示字数
```

## 五、边界条件（第二轮）

- `KeyboardArrowRight` 来自 `material-icons-core`（core 内置的常用图标之一），不依赖 extended。
- `Tag(text, color, background)` 三参数签名，与身份卡的「当前」标签一致。
- 容器 `SurfaceAlt` + 按下 `Surface`：两者在深浅主题下都存在且相邻，反相可见；不要改成 `Transparent`，否则容器内会失去按下反馈。
- 单项左右各 2dp 外边距是刻意的：容器 12dp 圆角 + 内块 9dp 圆角，视觉上形成"槽内按钮"的层次。
- 文字 9sp 已接近可读下限；若设备缩放较大仍嫌小，改 `10.sp` 即可，容器高度自动适应的只是 1dp 级别。
