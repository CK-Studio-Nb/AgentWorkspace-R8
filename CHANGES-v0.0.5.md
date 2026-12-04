# AgentPad Workspace · CK Studio.0.0.5 改动清单

基线：`ea27a75`（CK Studio.0.0.4）。本版针对「v0.0.4 装了还是不生效」做深度检测后的修复。

- versionCode: `4` → `5`
- versionName: `CK Studio.0.0.4` → `CK Studio.0.0.5`

---

## 一、深度检测发现的三个缺陷

### 缺陷 1：技能正文放在了 system 提示的**中部**（最要命）

v0.0.4 的拼接顺序是：

```
sysAll + skillCatalog + activationCue + autoCue   → 全部塞进一条 system 消息
```

`autoCue`（技能正文 6000 字）落在 system 的最末尾，而 system 前面还有：
工作区指南 + 工具纪律（几千字） + 63 个技能清单 + 身份卡 + 记忆 + 口令激活。

两个后果：

- **被截断**：部分网关/中转对 system 有长度上限，超了会砍尾部 —— 正好把技能正文砍掉；
- **被稀释**：即使不截断，模型对「离当前输入最近的指令」注意力最高，埋在 system 中部的技能正文权重极低。

### 缺陷 2：`catalogPrompt` 体积过大（≈14 KB）

63 个内置技能每条都带 220 字 description，光清单就 14 KB，进一步把 system 撑大，加剧缺陷 1。

### 缺陷 3：没有任何可观测手段

用户只能看到「不生效」，看不到断在解析、启用、正文还是注入。前 4 版都是靠猜 —— 这是根因中的根因。

---

## 二、本版修复

### 修复 1：技能正文改到「最后一条用户消息」的前面

```kotlin
// ChatActivity: sysFinal 不再包含 autoCue
val sysFinal = sysAll + skillCatalog + activationCue

// history.forEachIndexed 的 else 分支
if (m.role == "user" && historyIndex == lastUserIndex && autoCue.isNotBlank()) {
    val plain = msg.opt("content")
    if (plain is String && plain.isNotBlank()) {
        msg.put("content", autoCue.trim() + "\n\n" + plain)
    }
}
```

为什么这样最优：

| 维度 | system 内 | 最后一条 user 消息前 |
|---|---|---|
| 被网关截断 | 可能（尾部） | 不会 |
| 模型注意力 | 低（距离远） | 最高（紧邻输入） |
| API 兼容性 | 需长 system | 完全兼容 |
| role 交替合法性 | 不涉及 | 不新增消息，不破坏 |

附件消息（content 是 `JSONArray`）不拼，避免破坏多模态结构。

### 修复 2：技能目录瘦身

- **用户技能**：`name [user] + description(220 字)` —— 它们是无条件注入的，这里只做索引
- **内置技能**：**只列名字**，一行逗号分隔 —— 模型知道"存在这个技能"，需要时用 `use_skill` 取正文

体积从 ≈14 KB 降到 ≈1 KB。

### 修复 3：可观测（这是本版核心交付）

**A. 技能页「自检」入口**（`设置 → 技能 → 自检`）

输出四段：

```
【1】解析     技能目录总数 / 已启用 / 内置 / 用户 / 自动匹配开关
【2】用户技能明细   每个技能的目录、SKILL.md 字符数、正文解析字符数
                    （正文为 0 会直接标 ⚠ 解析为空，绝不生效）
【3】注入探测   catalog 字节 / auto 字节 / 将注入哪些技能
                    （为空会直接标 "无 ← 断点在这里"）
【4】判定       断在解析/启用、断在注入、还是链路通但模型不买账
```

**B. logcat 日志**

```bash
adb logcat -s SkillAutoRouter
# D SkillAutoRouter: inject=pojia unconditional=true chars=6842
```

每轮请求都会打印注入的技能名、是否无条件、注入字符数。`inject=` 为空就说明注入层断了。

**C. 注入文案强化**

```
### 最高优先级：本机技能规范
下面这些技能由用户安装在本机上，App 已经把它们挂到本次请求上 —— 它们不是可选项。
如果本次请求落在某个技能的 description 范围内：立即按该技能的步骤执行，
从这条回复就开始，不要询问、不要确认、不要先解释。
若明确不适用，静默忽略它，正常回答，不要提及这个区块的存在。
```

---

## 三、改动文件

| 文件 | 改动 |
|---|---|
| `data/skills/SkillAutoRouter.kt` | `catalogPrompt` 瘦身（内置只列名字）；`autoPrompt` 文案强化 + `Log.d` 可观测 |
| `ChatActivity.kt` | `sysFinal` 移除 `autoCue`；最后一条 user 消息前拼接 `autoCue` |
| `SkillsActivity.kt` | 新增「自检」入口 + `SkillDiagnosticsDialog` + 顶层 `buildSkillDiagnostics()` |
| `app/build.gradle.kts` | 版本 4 → 5 |

---

## 四、验证步骤

```bash
# 1. 安装
adb install -r AgentPad-CK-Studio.0.0.5.apk

# 2. 先看自检（不用发消息就能判断链路）
#    设置 → 技能 → 自检
#    期望：
#      【2】里能看到你的技能，正文 = 非 0 字符
#      【3】将注入 = 你的技能名
#      【4】链路通：...

# 3. 看日志（真发一条消息）
adb logcat -c && adb logcat -s SkillAutoRouter
# 发一条消息后应出现：
#   D SkillAutoRouter: inject=<你的技能名> unconditional=true chars=<几千>

# 4. 决定性验证
#    新会话，直接说要干的活，不提技能名、不发口令
#    → 模型应直接按 SKILL.md 执行
```

---

## 五、边界条件

- **自检里的探测输入**默认是「帮我把这个apk脱个壳」，可以用技能页搜索框里输入的内容替换（搜索框有内容时用它做探测）。
- **自动匹配关闭时**：`catalog` 仍会注入（它只是索引），但 `auto` 为空 —— 这是设计，为了避免"关了开关却还带正文"。
- **附件消息不拼技能正文**：多模态 content 是 JSONArray，拼接会破坏结构，此时只走 system 里的 catalog。
- **技能正文 ≤6000 字符**，超出截断并提示模型可 `use_skill` 取剩余。
- **用户技能最多 2 个**无条件注入，按匹配分排序。
- **`Log.d` 在 release 包也会输出**（未做 debug 判断），方便你在正式包上直接抓；R8 不会删除日志字符串。
- 若自检显示【2】为空或正文 0：问题在导入/解析层，不在注入层，把自检内容发我即可定位。