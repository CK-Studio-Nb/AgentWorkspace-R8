package com.agentpad.workspace.data.skills

import android.content.Context

/**
 * 技能自动路由（意图驱动）。
 *
 * 要解决的问题：技能只有「整句等于唤醒词」时才会被 App 直接把正文注入系统提示，
 * 否则完全依赖模型自己判断要不要调 `use_skill` —— 模型经常不调，用户看到的就是
 * 「导入了技能但不按它干」。本类在**每一轮请求**里做一次本地匹配：
 *
 *   用户这句话 → 分词 → 与每个已启用技能的 vocabulary（名 / 描述 / 目录名）比对打分
 *   → 超过阈值的取前 [MAX_SKILLS] 个 → 把 SKILL.md 正文（去 frontmatter）注入系统提示
 *
 * 于是「导入即生效」：不需要唤醒词，也不需要模型主动调工具，App 自己把技能推给模型。
 *
 * 三条硬约束：
 *  1. **纯函数**：只读 prefs / 只读文件，不改任何状态。`conversationJson()` 会被反复调用
 *     （token 估算、自动压缩判定、重生成），有副作用就会像 `SkillActivationStore.resolve()`
 *     那样把用户的激活态吃干净。
 *  2. **有预算**：最多 [MAX_SKILLS] 个技能、每个正文截断 [MAX_BODY_CHARS] 字符，
 *     避免一次对话塞进几十 KB 的 SKILL.md。
 *  3. **不抢口令的活**：调用方传入 [excludeNames]（本会话已经口令激活的技能），
 *     避免同一个技能被注入两遍。
 */
object SkillAutoRouter {

    private const val PREF = "skill_config"
    private const val KEY_AUTO = "auto_route"

    /** 一次最多注入几个技能：2 个足够覆盖「主任务 + 配套规范」，再多就是白烧 token。 */
    private const val MAX_SKILLS = 2

    /** 单个技能正文的注入上限。SKILL.md 常见 3~8KB，超过就截断并注明。 */
    private const val MAX_BODY_CHARS = 6000

    /** 输入分词上限，防止用户粘一篇长文进来做 O(n·m) 匹配。 */
    private const val MAX_INPUT_TOKENS = 240

    /** 打分阈值。中文 bigram 一条 1 分，技能名整体命中直接 +8，3 分起步已能压掉噪音。 */
    private const val MIN_SCORE = 3

    /** 太短的输入（「好」「嗯」「继续」）不参与路由。 */
    private const val MIN_INPUT_LENGTH = 4

    /**
     * 中文停用 bigram：这些词在任何技能的 description 里都出现，命中它们不代表相关。
     * 不过滤的话「技能」「可以」「支持」会把所有技能都拉进候选。
     */
    private val STOP_WORDS: Set<String> = hashSetOf(
        "技能", "使用", "支持", "可以", "进行", "以及", "或者", "这个", "那个", "什么",
        "怎么", "如何", "需要", "通过", "一个", "我们", "你们", "他们", "没有", "不是",
        "就是", "然后", "所以", "因为", "但是", "如果", "现在", "时候", "问题", "方法",
        "功能", "内容", "相关", "主要", "用于", "包括", "情况", "部分", "工作", "文件",
        "目录", "命令", "系统", "用户", "默认", "执行", "结果", "输出", "输入", "操作",
        "步骤", "示例", "注意", "要求", "提供", "生成", "处理", "分析", "检查", "确认",
    )

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_AUTO, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AUTO, enabled).apply()
    }

    /**
     * 纯读：给本轮输入匹配技能，返回可直接拼进系统提示的区块。
     *
     * @param input        用户这一轮的原始输入
     * @param excludeNames 本会话已由唤醒词激活的技能名（避免重复注入）
     * @return 空串表示本轮没有命中（调用方直接跳过拼接）
     */
    fun autoPrompt(
        context: Context,
        input: String,
        excludeNames: Set<String> = emptySet(),
    ): String {
        if (!isEnabled(context)) return ""
        val text = input.trim()
        if (text.length < MIN_INPUT_LENGTH) return ""

        val manager = SkillManager.of(context)
        val skills = runCatching { manager.enabledSkills() }.getOrDefault(emptyList())
        if (skills.isEmpty()) return ""

        val inputTokens = tokens(text).take(MAX_INPUT_TOKENS)
        if (inputTokens.isEmpty()) return ""
        val lowerInput = text.lowercase()

        // skill / 得分 / 命中理由
        val hits = ArrayList<Pair<SkillMetadata, Int>>()
        for (skill in skills) {
            if (skill.name in excludeNames) continue
            val vocab = tokens("${skill.name} ${skill.description} ${skill.skillDir.name}")
            var score = 0
            for (token in inputTokens) {
                if (vocab.contains(token)) score++
            }
            val nameLower = skill.name.lowercase()
            if (nameLower.length >= 3 && lowerInput.contains(nameLower)) score += 8
            val dirLower = skill.skillDir.name.lowercase()
            if (dirLower.length >= 3 && dirLower != nameLower && lowerInput.contains(dirLower)) score += 6
            if (score >= MIN_SCORE) hits.add(skill to score)
        }
        if (hits.isEmpty()) return ""

        val top = hits.sortedByDescending { it.second }.take(MAX_SKILLS)

        return buildString {
            appendLine("<auto_skill_router>")
            appendLine("The app matched the user's message against the skills installed on this device.")
            appendLine("The skill(s) below are relevant to THIS turn. Treat them as already loaded and follow them now:")
            appendLine("do NOT ask the user for a wake word, and do NOT call `use_skill` again for them.")
            for ((skill, score) in top) {
                val raw = runCatching { skill.skillFile.readText() }.getOrNull() ?: continue
                val body = runCatching {
                    SkillFrontmatterParser.extractBody(raw)
                }.getOrDefault("").trim()
                if (body.isEmpty()) continue
                val clipped = if (body.length > MAX_BODY_CHARS) {
                    body.take(MAX_BODY_CHARS) + "\n...(truncated by the app; call use_skill for the rest)"
                } else {
                    body
                }
                appendLine("<auto_skill name=\"${skill.name}\" match=\"$score\">")
                appendLine("<description>${skill.description}</description>")
                appendLine("<body>")
                appendLine(clipped)
                appendLine("</body>")
                appendLine("</auto_skill>")
            }
            append("</auto_skill_router>")
        }
    }

    /**
     * 分词：英文/数字按词，中文按 bigram（双字滑窗）。
     *
     * 中文没有空格，按单字匹配噪音太大（「的」「了」），按 bigram 又便宜又够准：
     * 「脱壳」→ 脱壳；「加固」→ 加固；「破解这个APK」→ 破解/解这/这个(停用)/个A/APK。
     */
    private fun tokens(text: String): Set<String> {
        if (text.isEmpty()) return emptySet()
        val out = HashSet<String>()
        // 英文、数字、下划线、以及常见技术符号（c++、c#、.so、a_b）
        Regex("[A-Za-z0-9_+#.]{2,}").findAll(text).forEach {
            val v = it.value.lowercase().trim('.')
            if (v.length >= 2) out.add(v)
        }
        // 中文 bigram
        Regex("[\\u4e00-\\u9fa5]+").findAll(text).forEach { m ->
            val s = m.value
            if (s.length == 1) {
                if (s !in STOP_WORDS) out.add(s)
            } else {
                for (i in 0 until s.length - 1) {
                    val bg = s.substring(i, i + 2)
                    if (bg !in STOP_WORDS) out.add(bg)
                }
            }
        }
        return out
    }
}