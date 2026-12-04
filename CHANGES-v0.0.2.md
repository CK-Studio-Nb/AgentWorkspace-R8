# AgentPad Workspace · CK Studio.0.0.2 改动清单

相对基线 commit `f22ed88`（R8 shrink+optimize 已开启的版本），本版为 `92600aa`。

- versionCode: `1` → `2`
- versionName: `CK Studio.0.0.1` → `CK Studio.0.0.2`
- 包名不变：`com.agentpad.workspace.opensource`（可覆盖安装，无需卸载）

---

## 一、去掉「必须设激活词才能用」的隐式门槛

### 根因

`SkillManager.ensureBuiltinSkillsEnabledByDefault()` 只在「prefs 里从未写过 `enabled` 集合」时执行一次。
升级后新增的内置技能永远停留在未启用状态，`enabledSkills()` 取不到它们 →
`ToolRegistry.loadSkills()` 的 `available` 里没有 → `activationIndex()` 里也没有 →
表现为「怎么设激活词都不生效」。

### 改动

| 文件 | 位置 | 改动 |
|---|---|---|
| `app/src/main/java/com/agentpad/workspace/data/skills/SkillManager.kt` | `companion object` | 新增 `KEY_DISABLED = "disabled"` |
| 同上 | `setEnabled()` | 关闭技能时写入 `disabled` 集合；开启时从中移除 |
| 同上 | 新增 `disabledNames()` | 暴露「用户亲手关掉的技能」集合 |
| 同上 | `ensureBuiltinSkillsEnabledByDefault()` | 由「一次性」改为「每次启动补齐」，跳过 `disabled` 里的名字 |
| 同上 | `activationIndex()` | 技能无 `activation` 时用**技能名**兜底，发技能名即可唤醒 |
| `app/src/main/java/com/agentpad/workspace/ai/ToolRegistry.kt` | `loadSkills()` 系统提示 | 明确「无激活词的技能照常 `use_skill`」，禁止以「没有激活词」为由跳过 |
| 同上 | 技能 XML | 新增 `<source>builtin\|user</source>` |
| `app/src/main/java/com/agentpad/workspace/ai/ToolProtocol.kt` | SKILLS 段 | 同步说明「每个已启用技能无需口令即可用」 |
| `app/src/main/java/com/agentpad/workspace/data/SkillStore.kt` | `activationPrompt()` | 注入文案由「activation keyword」改为「wake word (or the skill's own name)」 |

### 效果

- 不设任何激活词，模型按 `description` 匹配后主动调 `use_skill`，技能正常生效。
- 想手动唤醒：直接发技能名（兜底口令）。
- 想退出：发「退出<技能名>」或「关闭技能」——`SkillActivationStore.isOffCommand()` 原本就支持按技能名退出，无需改动。
- 用户亲手关掉的内置技能不会被自动补启，选择被尊重。

---

## 二、设置 → 技能 分组显示

| 文件 | 位置 | 改动 |
|---|---|---|
| `app/src/main/java/com/agentpad/workspace/SkillsActivity.kt` | `Content()` | 新增 `builtinFiltered` / `customFiltered` 两个分组 |
| 同上 | `LazyColumn` | 拆成两段：`SectionLabel("内置技能 · N", 右侧"随 App 自带")` + `SectionLabel("我的技能 · M", 右侧"导入 / 自建")` |
| 同上 | `LazyColumn` | 分组的 `item`/`items` 均带 `key` 前缀（`builtin:` / `custom:` / `header_*`），避免复用冲突 |
| 同上 | `LazyColumn` | 搜索无结果时给「没有匹配「xxx」的技能」提示，替代空白列表 |

---

## 三、UI 文案

| 文件 | 位置 | 改动 |
|---|---|---|
| `SkillsActivity.kt` | `SkillCard` | 无口令时按钮文案：`设置激活词` → `唤醒词（可选）· 不设也能用` |
| 同上 | `ActivationDialog` | 说明改为「不填也完全能用：模型会根据技能描述自动调用」 |
| 同上 | `ActivationDialog` | 留空提示改为「留空 = 不设唤醒词。这个技能照样能用，发技能名也能直接唤醒」 |

---

## 四、构建侧（沿用上一版，未改动）

| 文件 | 内容 |
|---|---|
| `app/build.gradle.kts` | `release`: `isMinifyEnabled = true` / `isShrinkResources = true`，`-dontobfuscate` |
| `.github/workflows/android.yml` | 生成 CI 签名密钥 + `apksigner verify` + 发 Release |

---

## 五、验证步骤

```bash
# 1. 编译（云端）
gh workflow run "Build APK" --repo CK-Studio-Nb/AgentWorkspace-R8 --ref main

# 2. 本地确认版本号与签名
aapt dump badging AgentPad-CK-Studio.0.0.2.apk | grep -E "^package|sdkVersion|native-code"

# 3. 确认 R8 收缩仍然生效（应输出 0）
unzip -p AgentPad-CK-Studio.0.0.2.apk classes.dex | strings | grep -c "me/rerere/hugeicons"

# 4. 确认分组：设置 → 技能，应看到两段标题
#    「内置技能 · N」/「我的技能 · M」

# 5. 确认无需口令可用：新建一个不填唤醒词的技能，直接说它的用途，模型应调用 use_skill
```

---

## 六、边界条件

- 兜底口令是**技能名**本身，整句相等才触发；技能名超过 32 字符时不会被 `MAX_COMMAND_LENGTH` 放行。
- 兜底口令不写入 prefs，只影响 `activationIndex()` 的匹配结果，用户在技能页手填口令后以手填为准。
- `disabled` 集合是新增键，旧版本升级上来时为空集，所有内置技能会被补启一次。
- 同名技能「用户技能覆盖内置技能」（`mergeWithBuiltinSkills` 既有语义，未改动）。