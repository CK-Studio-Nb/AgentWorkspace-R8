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