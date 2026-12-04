# AgentPad Workspace · CK Studio.0.0.8 改动清单

基线：`d6a8b34`（CK Studio.0.0.7）。

**本版未构建 APK**，仅改源码。构建需另行指令。

- versionCode: `7` → `8`
- versionName: `CK Studio.0.0.7` → `CK Studio.0.0.8`

---

## 一、输入框改为悬浮

### 之前为什么透不出字

`activity_chat.xml` 是 LinearLayout 上下分区：

```
FrameLayout(weight=1)  ← messages + topbar
ComposeView composer   ← 独占一行，在列表「下方」
EditText(1dp)
```

列表永远止于 composer 顶部，内容不可能出现在输入框下面。

### 现在

composer 移进 `FrameLayout`，贴底悬浮：

```xml
<FrameLayout ... android:layout_weight="1">
    <ComposeView id="compose_messages" match_parent/match_parent />
    <ComposeView id="compose_topbar"   match_parent/wrap_content gravity="top" />
    <ComposeView id="compose_composer" match_parent/wrap_content
                 android:layout_gravity="bottom"
                 android:layout_marginBottom="6dp" />
</FrameLayout>
```

列表铺满到底，输入框浮在内容之上，底边留 6dp 间隙。

### 往上移一点

`AgentComposer` 新增参数：

```kotlin
/**
 * 输入框与屏幕底边之间的额外间距。越大，输入框离底边越远，下方露出的内容越多。
 */
bottomGap: Dp = 8.dp,
```

外层 padding 由固定 `bottom = 8.dp` 改为 `bottom = bottomGap`，水平 8dp → 10dp。
`ChatActivity` 传 `bottomGap = 14.dp` —— 比原来再抬 6dp。

### 下方能“轻微看到文字”

新增实测高度状态：

```kotlin
private val composerHeightPx = mutableStateOf(0f)

binding.composeComposer.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
    val h = (bottom - top).toFloat()
    if (h > 0f && h != composerHeightPx.value) composerHeightPx.value = h
}
```

列表底部留白 = 实测高度 − 22dp：

```kotlin
contentBottomPadding = with(LocalDensity.current) {
    (composerHeightPx.value.toDp() - 22.dp).coerceAtLeast(0.dp)
}
```

> 注：`contentBottomPadding` 之前**从未被传过**（默认 0），最后一条消息其实一直被输入框挡住一截。这次一并修掉。

减 22dp 让内容延伸到输入框下方，配合 composer 自带的底部渐变遮罩（`drawWithCache`），滚到底时文字从输入框下沿渐渐淡出 —— 正是“轻微看到一点”。

### 悬浮感

`Surface` 增加 `shadowElevation = 10.dp`（原来只有 1dp 描边，挪到内容之上会糊在一起）。

---

## 二、低端机点击弹窗卡顿

### 根因

聊天页有几个**永不停止**的渲染源叠在一切之上：

| 源 | 行为 |
|---|---|
| 视频背景 `VideoView` | 独立 Surface，持续解码 + 合成 |
| 动画背景 `AnimatedBackgroundView` | 持续重绘 |
| 侧栏 `graphicsLayer` scale | 每帧重新栅格化整块 290dp 面板 |
| 输入框 `drawWithCache` 渐变 | 滚动时每帧重绘 |

弹窗是**新的 Dialog 窗口**，它不会让背景停下来。于是点开任何弹窗时，背景仍在全速解码，和弹窗首帧抢同一帧预算 → 点击后卡一下。

### 修复：新增 `ui/PerfPolicy.kt`

```kotlin
object PerfPolicy {
    fun isLowEnd(context: Context): Boolean   // 结果缓存，进程内不变
    fun firstFrame(path: String): Bitmap?     // 抽帧后立即 release 解码器
}
```

判定口径（任一成立即低端）：

- `ActivityManager.isLowRamDevice` —— 系统自标的内存受限设备
- `SDK_INT < 29` —— Android 10 以下
- `availableProcessors() <= 4` —— 4 核及以下

### 三处降级

**1. 视频背景 → 静态首帧**（`ChatBackground.kt`）

```kotlin
ChatBackgroundStore.TYPE_VIDEO -> {
    Box(Modifier.fillMaxSize().background(AColors.Paper))
    if (lowEnd) {
        val frame = remember(config.videoPath) { PerfPolicy.firstFrame(config.videoPath) }
        if (frame != null) Image(frame, null, ContentScale.Crop, Modifier.fillMaxSize())
    } else {
        VideoBackground(config.videoPath, config.videoVolume, Modifier.fillMaxSize())
    }
}
```

`firstFrame()` 用 `MediaMetadataRetriever` 抽 0.1s 处一帧（避开常见的黑首帧），`finally { release() }` 释放。
之后弹窗 / 滚动 / 键盘弹出都不再有解码线程参与合成。

**2. 动画背景 → 只保留纸面底衬**

```kotlin
if (!lowEnd) AnimatedBackgroundView(config.animatedId, config.speed, Modifier.fillMaxSize())
```

**3. 侧栏缩放 → 只保留位移**（`ChatSidebar.kt`）

```kotlin
val panelScale = if (lowEnd) 1f else 0.88f + 0.12f * p
```

去掉 `graphicsLayer` 的 scale 变化，避免每帧重新栅格化整块面板。

> 高端机行为完全不变 —— 三处都是 `if (lowEnd)` 分支。

---

## 三、改动文件

| 文件 | 改动 |
|---|---|
| `res/layout/activity_chat.xml` | composer 移入 FrameLayout，`layout_gravity="bottom"` + `marginBottom=6dp` |
| `ui/AgentComposer.kt` | 新增 `bottomGap: Dp = 8.dp`；水平 padding 8→10dp；`shadowElevation = 10.dp`；新增 `Dp` import |
| `ChatActivity.kt` | 新增 `composerHeightPx` + 布局监听；传 `bottomGap = 14.dp`；传 `contentBottomPadding = height − 22dp`；新增 `dp` import |
| `ui/PerfPolicy.kt` | **新增**：低端判定 + 视频首帧抽取 |
| `ui/ChatBackground.kt` | 视频/动画背景在低端机降级 |
| `ui/ChatSidebar.kt` | 低端机去掉面板 scale |
| `app/build.gradle.kts` | 版本 7 → 8 |

---

## 四、验证步骤（构建后）

```bash
adb install -r AgentPad-CK-Studio.0.0.8.apk

# 1. 悬浮
#    聊天页滚动，输入框应浮在内容之上、底边留缝
#    滚到底：最后一条文字应延伸到输入框下沿并渐隐（不是被硬切掉）

# 2. 键盘
#    点输入框弹键盘：输入框应随键盘上移，不遮挡、不跳动

# 3. 低端机降级（可用 adb 临时压低核数/内存模拟，或直接在旧机上验）
#    若背景设为视频：旧机上应显示静态画面（不播放），
#    点弹窗时不再有"卡一下"
#    动画背景在旧机上不再持续动

# 4. 高端机回归
#    视频背景仍正常播放、动画背景仍动、侧栏仍有缩放 —— 行为不应改变
```

---

## 五、边界条件

- **悬浮后 composer 不再占 LinearLayout 一行**，`FrameLayout` 会吃满剩余高度；列表必须靠 `contentBottomPadding` 留白，否则最后一条被完全遮住（本版已传，之前是 0）。
- **`composerHeightPx` 首次为 0** → `contentBottomPadding = 0`，第一帧列表可能贴底；布局完成后 `addOnLayoutChangeListener` 立刻回填，仅一帧。
- **`- 22.dp` 是露出量**：调大变多（文字压到输入框后面更多），调小变少。不建议小于 12dp，否则看不出"下方有字"。
- **键盘弹出**：composer 在 `FrameLayout` 内，`imePadding()` 仍然生效（`floatingMode=false`），输入框随键盘上移；若改用 `floatingMode=true` 会同时隐藏附件与全屏按钮，本版刻意没走那条路。
- **`PerfPolicy.isLowEnd` 结果缓存**，运行时不随系统负载变化；如需动态调整要重启进程。
- **`firstFrame()` 在低端机首帧会做一次 IO + 解码**（一次性），之后只有静态 Bitmap，不再有解码。
- **`SDK_INT < 29` 一律算低端**：这是保守选择，Android 10 以下设备上 Compose 的视频合成普遍吃力；若你有老旗舰想保留视频背景，把该条件去掉即可。
- 本版**未 push**，仓库 `main` 仍停在 `ec25c24`（v0.0.6）。