# AgentPad Workspace · CK Studio.0.0.3 改动清单

基线：`92600aa`（CK Studio.0.0.2）。本版目标：**技能导入即生效（意图驱动），不再依赖唤醒词**，并继续优化技能页 UI。

- versionCode: `2` → `3`
- versionName: `CK Studio.0.0.2` → `CK Studio.0.0.3`
- 包名不变：`com.agentpad.workspace.opensource`

---

## 一、新增：技能自动路由（核心）

### 之前的行为

技能正文只有在「用户整句等于唤醒词」时才由 App 注入，否则只能靠模型自觉调用 `use_skill`。
模型不调用 → 用户看到「导入了技能但它不照做」。

### 现在的行为

**每一轮**由 App 侧本地匹配：用户这句话分词 → 与所有已启用技能的 vocabulary 比对打分 → 取前 2 名 → 直接把 SKILL.md 正文注入系统提示。

### 新增文件

`app/src/main/java/com/agentpad/workspace/data/skills/SkillAutoRouter.kt`

| 项 | 值 | 说明 |
|---|---|---|
| `MAX_SKILLS` | 2 | 一轮最多注入 2 个技能 |
| `MAX_BODY_CHARS` | 6000 | 单个技能正文截断上限 |
| `MAX_INPUT_TOKENS` | 240 | 输入分词上限，防长文 O(n·m) |
| `MIN_SCORE` | 3 | 打分阈值 |
| `MIN_INPUT_LENGTH` | 4 | 「好」「嗯」不参与路由 |
| 技能名整体命中 | +8 | `lowerInput.contains(name)` |
| 目录名整体命中 | +6 | 兜底同义名 |
| token 命中 | +1/个 | 中文按 bigram，英文按词 |

分词策略：
- 英文/数字/技术符号：`[A-Za-z0-9_+#.]{2,}` → 小写
- 中文：连续汉字段切 **bigram**（「脱壳」→脱壳，「加固」→加固）；单字仅当不再停用词表内
- 停用 bigram 表（约 60 条）：`技能/使用/支持/可以/进行/文件/目录/命令/系统/用户/默认/执行/结果/输出/分析/检查…`，不过滤会把所有技能都拉进候选

### 三条硬约束

1. **纯函数**：只读 prefs + 只读文件。`conversationJson()` 会被反复调用（token 估算、自动压缩判定、重生成），有副作用就会像 `SkillActivationStore.resolve()` 那样吃掉用户的激活态。
2. **有预算**：2 个技能 × 6000 字符上限。
3. **不抢口令的活**：调用方传 `excludeNames`（本会话已口令激活的技能），避免重复注入。

### 注入格式

```xml
<auto_skill_router>
The app matched the user's message against the skills installed on this device.
The skill(s) below are relevant to THIS turn. Treat them as already loaded and follow them now:
do NOT ask the user for a wake word, and do NOT call `use_skill` again for them.
<auto_skill name="apk-reverse" match="12">
<description>...</description>
<body>
（SKILL.md 正文，去掉 frontmatter）
</body>
</auto_skill>
</auto_skill_router>
```

### 接入点

| 文件 | 位置 | 改动 |
|---|---|---|
| `ChatActivity.kt` | `conversationJson()` | 新增 `autoCue`；新增 `sysFinal = sysAll + activationCue + autoCue`；6 个 mode 分支全部改用 `sysFinal` |
| `ai/ToolRegistry.kt` | `loadSkills()` 系统提示 | 新增一行：App 可能已注入 `<auto_skill_router>`，其中技能视为已加载，不要再调 `use_skill` |

注入口令优先级：自定义提示词 → 身份卡 → 记忆 → **口令激活** → **自动路由**。
技能必须压在人格/文风之上（SKILL.md 要求覆盖默认人格）。

---

## 二、UI 优化（设置 → 技能）

| 文件 | 位置 | 改动 |
|---|---|---|
| `SkillsActivity.kt` | `Content()` | 新增 `autoRoute` 状态，绑定 `SkillAutoRouter.isEnabled/setEnabled` |
| 同上 | 顶部 | 新增「自动匹配」开关卡片：开=「导入即生效：按你这轮的话自动加载相关技能，不用喊唤醒词」；关=「只有喊唤醒词、或模型主动调用时才会用技能」 |
| 同上 | 副标题 | `内置 N · 我的 M · 已启用 K / 共 T 个` |
| 同上 | `SkillCard` | 删掉分组后冗余的「内置」小标签（分组标题已说明来源） |

---

## 三、沿用 v0.0.2 的改动

- 内置技能每次启动自动补齐启用（跳过用户亲手关掉的，`KEY_DISABLED`）
- 无口令时用技能名兜底唤醒；「退出<技能名>」可退出
- 提示词明确「无激活词的技能照常 use_skill」
- 技能页分组：内置 / 我的
- R8 shrink+optimize 开启，`-dontobfuscate` 保留可读栈

---

## 四、验证步骤

```bash
# 1. 版本与签名
aapt dump badging AgentPad-CK-Studio.0.0.3.apk | grep -E "^package|sdkVersion|native-code"
# → versionCode='3' versionName='CK Studio.0.0.3'

# 2. 自动路由代码确实编进 dex
unzip -p AgentPad-CK-Studio.0.0.3.apk classes.dex | grep -ac "auto_skill_router"   # 期望 ≥1
unzip -p AgentPad-CK-Studio.0.0.3.apk classes.dex | grep -ac "自动匹配"            # 期望 ≥1

# 3. 真机验证（关键）
#    a) 设置 → 技能 导入一个技能，不设任何唤醒词；
#    b) 新开会话，直接说该技能负责的活儿（不要提技能名）；
#    c) 模型应直接按 SKILL.md 的步骤干，而不是问「要不要用某技能」。
#    d) 把「自动匹配」开关关掉，重复 b)：应恢复成只靠模型自觉调用。

# 4. 回归：确认没有重复注入
#    给技能设一个唤醒词 → 发该口令 → 检查 system prompt 里 <auto_skill_router>
#    不应出现同名技能（excludeNames 生效）。
```

---

## 五、边界条件与已知取舍

- **阈值是启发式**：中文 bigram 匹配对「同义不同词」无能为力（用户说「拆包」而技能描述写「反编译」）。
  兜底始终存在：`<available_skills>` 清单 + 模型自主 `use_skill`，自动路由只是「提前帮模型一把」。
- **短输入不路由**：少于 4 字符（「好」「继续」）不参与匹配，避免连「好的」都触发技能。
- **多技能同时命中**：按分数取前 2，其余仍可通过 `use_skill` 加载。
- **token 预算**：最坏情况每轮多 ~12KB（2×6000 字符）。`targetSdk 30` / 32000 压缩阈值下占 ~10%，可接受；嫌重就把 `MAX_SKILLS` 调 1。
- **不改变会话激活态**：自动路由只注入本轮提示，不写 prefs、不置 active，所以下一轮会重新匹配（这正是「按你这轮的话」的语义）。
- **开关默认开**：`skill_config` / `auto_route`，默认 `true`。老用户升级后立即生效，无需操作。