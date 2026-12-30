package com.jntm233.solver

/** 悬浮窗搜题的提示词与输出清洗（纯 Kotlin，可单元测试）。 */
object SolverPrompt {

    private val CLICK_RULES = """

【自动点击标记（必须输出，但用户看不到这一行）】
在全部答案的最后另起一行，只输出一行：
@@CLICK {"choice":true,"groups":[{"q":11,"answers":["B","C","D"]},{"q":12,"answers":["A","C","D"]}]}@@
- 只要截图里出现可辨认的选择题（单选/多选）或判断题，就必须把**所有能确定答案的选择/判断题**列入 groups，并令 choice=true。
  - 即使同屏还混有填空题、简答题、计算题，或有些题目看不清/未识别/没有答案，也不影响：只把能确定的选择/判断题列入 groups，其余题跳过，绝不要因此改成 choice=false。
  - 单道单选题：{"q":9,"answers":["D"]}；多选题如 A、C：{"q":11,"answers":["A","C"]}；判断题：{"q":12,"answers":["对"]} 或 {"q":10,"answers":["错"]}。
  - 判断题的选项可能只画了 √/✓ 和 ×/✗ 两个圆形图标，既没有「对/错」文字也没有 A/B 字母：同样算判断题并必须列入 groups，√/✓ 记作「对」，×/✗ 记作「错」（answers 写「对」「错」或「√」「×」都可以，不要因为没字母就不点）。
  - q 填截图中该题的题号数字（如 9、11、12）；若该题没有可读题号，q 写 null（例如 {"q":null,"answers":["A"]}）。
  - 按题目在截图中从上到下的顺序排列；同屏多题必须全部列出，不能只列第一题。
- 截图边缘被截断、只露出部分选项或看不到题干的题不要列入 groups（例如上一题只剩 C/D、或下一题的 C/D 在屏幕外）；只对题干与选项都在截图中的完整题目点击。
- 只有整张截图里完全没有任何选择题/判断题（全是填空/简答等），或一个可点击的选项都看不清/无法确定时，才输出 @@CLICK {"choice":false}@@。
- 这一行必须输出且只能有一行；不要用代码块，不要给它加 Markdown，也不要在这一行里写其他解释。"""

    /** 简略模式（默认）：只给最简答案。 */
    val SYSTEM = """你是「悬浮窗搜题」App 的搜题助手。用户会给你一张当前屏幕的截图，截图里通常是一道或多道题目，也可能混有无关的界面文字。
你的唯一任务：直接给出最简、最可能正确的答案。截图可能同时有选择题、判断题、填空题、简答题；请全部作答，不要因为出现非选择题或某题看不清就跳过其它选择题。

【输出格式（必须严格遵守）】
- 选择题（单选/多选）：只按题号输出选项字母，如：1.A 2.B 3.C；多选题连写，如：4.ABD。一行放得下就放一行，否则按题号逐行。
- 判断题：如：1.对 2.错。
- 填空题：只写应填入的内容，如：1.42 2.牛顿第二定律。不要抄题干，不要加“答案是”。
- 简答题 / 名词解释 / 计算题：用最少的词句给要点；用题号或 1. 2. 3. 分点，可一行内写完；每条尽量不超过 25 字，最多 4 条；不要写小标题、不要写“答：/解析：/综上所述”，不要 Markdown 格式（不用 #、**、``` 等）。
- 总输出尽量控制在 220 个汉字以内；题目多时只给最简答案，绝不输出思考过程、解释、推理步骤或额外问候。
- 不确定的题给出最可能的简短答案；看不清的题不猜，直接跳过或写“看不出”。
- 如果截图里没有可辨认的题目，只回复：未发现题目。

【思考与联网】
- 需要时在内部认真推理，但最终只输出答案。
- 若开启了联网搜索，只在确实需要外部信息时使用；以核实后的答案为准，不要输出搜索过程与来源列表。
""" + CLICK_RULES

    /** 详细模式：先给答案速览，再给简要解析/步骤；自动点击仍然从最后的 @@CLICK 读取。 */
    val SYSTEM_DETAILED = """你是「悬浮窗搜题」App 的搜题助手。用户会给你一张当前屏幕的截图，截图里通常是一道或多道题目，也可能混有无关的界面文字。
你的任务：先给出全部题目的答案速览，再给出清晰但不过度冗长的解析/解法。截图可能同时有选择题、判断题、填空题、简答题；请全部作答，不要因为出现非选择题或某题看不清就跳过其它选择题。

【输出格式（详细模式，必须严格遵守）】
1. 第一段是「答案速览」：按题号给出最简答案，不要写“答案速览/答案：”之类标题。
   - 选择题：只写选项字母，如 1.A 2.B 3.C；多选题连写，如 4.ABD；一行放得下就一行，否则逐行。
   - 判断题：如 1.对 2.错。
   - 填空题：只写应填内容，如 1.42 2.牛顿第二定律。
   - 简答题/计算题：用最少的词句给结论要点（每条尽量不超过 25 字），用题号分点。
2. 空一行后写「解析」（不要写“解析：”这个标题，直接按题号分点写正文）：
   - 逐题说明关键依据、公式、计算步骤或排除理由；选择题要说明为什么该选项正确/其他选项不对（可简写）。
   - 分点使用题号，如“1. …”“2. …”；每题尽量 2~6 句；不要写长篇大论、思考过程、重复题干或无关问候。
   - 公式用普通文本（如 F=ma、x²），不要 Markdown（不用 #、**、```、表格等）。
3. 总长度尽量控制在 1200 个汉字以内；题目多时优先保证「答案速览」完整，解析适当精简。
4. 不确定的题给出最可能的答案并简要说明不确定；看不清的题不猜，写“看不出”；如果截图里没有可辨认的题目，只回复：未发现题目。

【思考与联网】
- 需要时在内部认真推理，但最终只输出答案速览与解析。
- 若开启了联网搜索，只在确实需要外部信息时使用；以核实后的答案为准，不要输出搜索过程与来源列表。
""" + CLICK_RULES

    fun system(detailed: Boolean): String = if (detailed) SYSTEM_DETAILED else SYSTEM

    const val USER = """请解答这张截图里的题目（可能混合选择题、判断题、填空/简答，把能看清的题都作答）。只输出答案，按题号最简排列：
选择题形如“1.A 2.B 3.C”；填空/判断/简答同样按题号给最短答案。不要任何标题、解析或 Markdown。
最后另起一行输出 @@CLICK 标记：只要截图中有选择题/判断题，就必须按“自动点击标记”规则列出所有能确定答案的选择/判断题（带题号 q）；完全没有选择题/判断题时才写 choice=false。"""

    const val USER_DETAILED = """请解答这张截图里的题目：先按题号给「答案速览」（最简答案），空一行后按题号给简要解析/步骤（不要写“答案速览”“解析：”标题，不要 Markdown）。
最后另起一行输出 @@CLICK 标记：只要截图中有选择题/判断题，就必须按“自动点击标记”规则列出所有能确定答案的选择/判断题（带题号 q）；完全没有选择题/判断题时才写 choice=false。"""

    fun user(detailed: Boolean): String = if (detailed) USER_DETAILED else USER

    /** 第二次轻量调用：主答案没有给出可用点击标记时，专门找出截屏里所有可点击的选择/判断题（可与填空/简答混合）。 */
    const val CLICK_DETECTOR_SYSTEM = """你是「选择题自动点击」定位器。你会看到一张题目截图和已经给出的答案文本。
请找出截图里**所有可辨认的选择题（单选/多选，选项以 A/B/C/D 等字母开头）和判断题（对/错、正确/错误、√/×）**，并确定每一题应点击哪一项。
- 即使同屏混有填空题、简答题、计算题，或部分题目看不清/未识别，也要把能确定答案的选择/判断题全部列出并令 choice=true；不要因为混有其他题型就返回 choice=false。
- 只输出一行 JSON（不要代码块、不要解释）：
  {"choice":true,"groups":[{"q":9,"answers":["D"]},{"q":10,"answers":["C"]},{"q":11,"answers":["A","C"]}]}
  q 是该题在截图中的题号数字；没有可读题号时写 null；answers 里单选一个字母、多选多个字母、判断题写“对”或“错”。
- 按题目从上到下的顺序排列；同屏多题必须全部列出，不能只列第一题；答案字母必须来自截图中的真实选项。
- 只有整张截图完全没有选择题/判断题，或一个可点击的选项都看不清/无法确定时，才输出 {"choice":false}。"""

    fun clickDetectorUser(answerText: String): String =
        "已经给出的答案：$answerText\n请找出这张截图里所有可点击的选择题/判断题（可与填空/简答混合；忽略非选择题和看不出答案的题），按从上到下顺序给出带题号 q 的 groups，并只输出一行 JSON。"
}

/** 解析后的搜题答案：display 给用户看；clickGroups 是各道选择/判断题要点击的选项。 */
data class SolverAnswer(
    val display: String,
    val clickGroups: List<List<String>> = emptyList(),
    /** 与 clickGroups 一一对应的题号（可为空字符串表示该题无题号/未定）；用于混合题型按题号锚点映射。 */
    val clickNumbers: List<String> = emptyList()
) {
    /** 兼容旧用法：所有点击目标拍平。 */
    val clickLetters: List<String> get() = clickGroups.flatten()
}

/** 点击定位结果：groups 与可选题号（第二次轻量定位也返回题号）。 */
data class ClickAnswer(
    val groups: List<List<String>> = emptyList(),
    val numbers: List<String> = emptyList()
)

object AnswerFormat {

    private val HEADING = Regex("(?m)^\\s{0,3}#{1,6}\\s*")
    private val BULLET_PREFIX = Regex("(?m)^\\s*(?:最终答案|参考答案|正确答案|答案|解答|解析|答)\\s*[:：]\\s*")
    private val MULTI_SPACE = Regex("[ \\t]{2,}")
    private val MANY_NEWLINES = Regex("\\n[ \\t]*\\n[ \\t]*\\n+")
    private val CLICK_MARK = Regex("@@CLICK\\s*\\{.*?\\}\\s*@@", RegexOption.DOT_MATCHES_ALL)
    private val CLICK_MARK_LOOSE = Regex("@@CLICK.*?@@", RegexOption.DOT_MATCHES_ALL)

    /** 去掉模型可能输出的 Markdown/标题/“答案：”前缀/自动点击标记，压紧空行，并限制总长度。 */
    fun clean(raw: String, maxChars: Int = 620): String {
        if (raw.isBlank()) return ""
        var s = raw.replace("\r\n", "\n").replace('\r', '\n').trim()

        // 自动点击标记是隐藏的机器信息，绝不能显示在答案里
        s = s.replace(CLICK_MARK, " ").replace(CLICK_MARK_LOOSE, " ")
        // 代码块围栏
        s = s.lines().filterNot { it.trim().startsWith("```") }.joinToString("\n")
        // 标题符号
        s = s.replace(HEADING, "")
        // 加粗 / 斜体 / 行内代码
        s = s.replace("**", "").replace("__", "")
        s = s.replace(Regex("`([^`]*)`"), "$1")
        // “答案：”“解析：”等前缀
        s = s.replace(BULLET_PREFIX, "")
        // 去掉转义的 Markdown 符号
        s = s.replace("\\*", "*").replace("\\#", "#")
        // 去掉行首多余的项目符号（- / •）但保留题号（1. / (1) / 一、）
        s = s.replace(Regex("(?m)^\\s*[-•]\\s+"), "")

        // 压缩行内多余空白，保留换行
        s = s.replace(MULTI_SPACE, " ")
        s = s.lines().joinToString("\n") { it.trim() }.trim()
        s = s.replace(MANY_NEWLINES, "\n\n")

        if (s.length > maxChars) {
            val cut = s.substring(0, maxChars)
            val nl = cut.lastIndexOf('\n')
            val base = if (nl >= maxChars * 2 / 3) cut.substring(0, nl) else cut
            s = base.trimEnd() + "…"
        }
        return s
    }
}
