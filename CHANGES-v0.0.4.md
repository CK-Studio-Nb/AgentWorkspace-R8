# AgentPad Workspace · CK Studio.0.0.4 改动清单

基线：`5c43d20`（CK Studio.0.0.3）。本版**修复 v0.0.3 的自动路由完全无效问题**，尚未云构建。

- versionCode: `3` → `4`
- versionName: `CK Studio.0.0.3` → `CK Studio.0.0.4`
- 包名不变：`com.agentpad.workspace.opensource`

---

## 一、v0.0.3 为什么无效（实测结论，不是猜测）

用同一套算法对 63 个内置技能的 SKILL.md 离线跑了一遍，暴露两个硬伤：

| 用户输入 | v0.0.3 判定 | 问题 |
|---|---|---|
| 帮我把这个 apk 脱个壳 | 命中 `seagull-reverse` / `mobile-security` / `mobile-reverse` | **真正的 `apk-reverse` 没进 top3** |
| 这个包帮我看看能不能破解 | 命中 `l-webrecon`（网页侦察） | 完全错误的技能 |
| 加固怎么脱 | **全 0，未命中** | 描述里没有「加固」二字 |
| 继续 | 命中 `rei-fallback` | 一个「继续」就把技能拉进来了 |

根因两条：

1. **`MIN_SCORE = 3` 定得太高**：中文短句实测只能命中 1~2 个 bigram（「apk 脱个壳」→ `{apk, 帮我, 我把, 这把, 脱个, 个壳}`），绝大多数轮次直接不注入。
2. **`MIN_SCORE = 1` 又会误命中**：内置 60+ 个技能里，随便一个 bigram（「看看」「帮我」）都能撞上某个技能，注入的是**无关技能的 6000 字正文**，比不注入更毁上下文。

结论：**纯本地关键词匹配不能作为唯一决策依据**。命中错技能 + 注入全文 = 模型被带偏，用户看到的就是「还是老样子」。

另外两个次要因素已一并修掉：

- 技能清单原来只塞在 `use_skill` 的**工具描述**里，`ToolProtocol.systemPrompt()` 正文完全不引用它 —— 很多模型对工具描述几乎不看。
- `ToolRegistry.loadSkills()` 只在 `ChatActivity` 构造时执行一次；在聊天页停留期间导入的技能，模型永远看不到。

---

## 二、这一版的策略（三层，任一层成立技能就在场）

### 第 1 层：用户技能**无条件注入**

```kotlin
// 用户自己导入的技能不参与关键词竞争，每一轮都在场
val userSkills = scored.filter { !it.first.builtin }
    .sortedByDescending { it.second }
    .map { it.first }
    .take(MAX_USER_INJECT)      // 2
```

这是「导入即生效」的**硬保证**：不管你说什么，你自己导入的技能正文都会进系统提示，并明确告知模型「它挂在每一轮上，描述覆盖当前任务就直接照做，无关就静默忽略」。

### 第 2 层：内置技能**高置信才注入**

```kotlin
val builtinConfident = scored
    .filter { it.first.builtin && it.second >= BUILTIN_MIN_SCORE }  // 6
    .take(MAX_BUILTIN_INJECT)                                      // 1
```

6 分 = 技能名/目录名整体出现在句子里（+8/+6），或 ≥3 个 token 交集。低于这条线的命中一律不注入，避免噪音。

### 第 3 层：常驻 `<skill_catalog>`

所有已启用技能的 `name + description(220 字) + [builtin|user]` 写进**系统提示正文**，每轮都在。模型即使不靠自动注入，也能按描述自主调 `use_skill`。

---

## 三、具体改动

| 文件 | 位置 | 改动 |
|---|---|---|
| `data/skills/SkillAutoRouter.kt` | 常量 | 删 `MIN_SCORE`/`MAX_MATCHED`/`MAX_FALLBACK`；新增 `MAX_USER_INJECT=2`、`MAX_BUILTIN_INJECT=1`、`BUILTIN_MIN_SCORE=6` |
| 同上 | `autoPrompt()` | 重写选择逻辑：用户技能无条件 + 内置技能高置信；`why` 标记区分 `user-installed` / `matched` |
| 同上 | 新增 `catalogPrompt()` | 生成常驻 `<skill_catalog>`（纯读，不用 `enabledSkills()` 以避开写 prefs） |
| 同上 | 停用词 | 补充 `适用/环境/以下/如下/当其/时应/应该/必须/能够/一起` |
| `ChatActivity.kt` | `conversationJson()` | 新增 `skillCatalog`，拼接顺序变为 `sysAll + skillCatalog + activationCue + autoCue` |
| 同上 | `onResume()` | 后台线程调用 `toolRegistry.loadSkills()`，从设置页返回即刷新技能注册 |
| `SkillsActivity.kt` | `SkillCard` | 新增 `autoLoad` 参数；用户技能且已启用时显示「自动加载」标记（生效的可见证据） |
| 同上 | 两处 `SkillCard` 调用 | 传 `autoLoad = autoRoute` |
| `app/build.gradle.kts` | 版本 | 3 → 4 |

---

## 四、验证步骤

```bash
# 1. 编译（尚未执行，需你确认后再跑）
gh workflow run "Build APK" --repo CK-Studio-Nb/AgentWorkspace-R8 --ref main

# 2. 产物检查
aapt dump badging AgentPad-CK-Studio.0.0.4.apk | grep -E "^package"
unzip -p AgentPad-CK-Studio.0.0.4.apk classes.dex | grep -ac "skill_catalog"        # ≥1
unzip -p AgentPad-CK-Studio.0.0.4.apk classes.dex | grep -ac "auto_skill_router"    # ≥1
unzip -p AgentPad-CK-Studio.0.0.4.apk classes.dex | grep -ac "自动加载"             # ≥1

# 3. 真机（决定性验证）
#    a) 导入你的「破甲」技能，唤醒词留空；
#    b) 技能卡片上应出现「自动加载」标记；
#    c) 新开会话，直接说要干的活（**不要提技能名、不要发口令**）；
#    d) 模型应直接按 SKILL.md 的步骤执行，而不是回「我没有相关技能」；
#    e) 对照组：把「自动匹配」关掉，重复 c)，行为应退化。
```

---

## 五、边界条件与取舍

- **用户技能句句都在场**：这是刻意的。代价是每轮多 1~2 个技能正文（各 ≤6000 字符）。
  如果你有多个用户技能且觉得太占上下文，把 `MAX_USER_INJECT` 调成 1。
- **内置技能可能不注入**：60+ 个内置技能在中文口语下很难达到 6 分，这是**故意**的 ——
  宁可交给 `<skill_catalog>` + 模型判断，也不要拿错技能污染上下文。
  想更激进就把 `BUILTIN_MIN_SCORE` 调到 2，同时把 `MAX_BUILTIN_INJECT` 保持 1。
- **用户技能多于 2 个时**：按分数排序取前 2；同分按目录顺序（`listSkills()` 里用户技能在内置之前）。
- **不影响会话激活态**：`autoPrompt` 仍是纯函数，不写 prefs、不置 active；
  口令激活（`activationPrompt`）优先级更高，且同名技能不会重复注入（`excludeNames`）。
- **阈值是启发式**：`BUILTIN_MIN_SCORE=6` 来自 63 个内置技能的离线实测，不是理论推导。
  你后续导入更多技能后，建议按第四节第 3 步重新验一遍。
- **未构建**：本版只改源码，`versionCode=4` 已就位，随时可推。