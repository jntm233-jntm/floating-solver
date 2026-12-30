package com.jntm233.solver

import android.util.Base64
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 搜题过程中的用户可读错误（短句，直接显示在悬浮窗里）。 */
class SolverException(message: String) : Exception(message)

/** 组织 DeepSeek Chat Completions 请求（单独拆出便于单元测试）。 */
object SolverRequestBuilder {

    fun maxTokens(thinking: String, detailed: Boolean = false): Int {
        val base = when (thinking) {
        SolverPrefs.THINKING_OFF -> 800
        SolverPrefs.THINKING_HIGH -> 8192
        SolverPrefs.THINKING_MAX -> 16384
        else -> 4096
        }
        // 详细模式要输出「答案速览 + 解析」，思考关闭时也给足 token；其余档位不变。
        return if (detailed) maxOf(base, 1800) else base
    }

    fun buildJson(
        jpegBase64: String,
        thinking: String,
        webSearch: Boolean,
        detailed: Boolean = false
    ): String {
        val effort = if (thinking in SolverPrefs.THINKING_OPTIONS) thinking else SolverPrefs.THINKING_LOW
        val content = JSONArray()
            .put(JSONObject().put("type", "text").put("text", SolverPrompt.user(detailed)))
            .put(
                JSONObject().put("type", "image_url").put(
                    "image_url",
                    JSONObject()
                        .put("url", "data:image/jpeg;base64,$jpegBase64")
                        .put("detail", "high")
                )
            )
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", SolverPrompt.system(detailed)))
            .put(JSONObject().put("role", "user").put("content", content))

        val body = JSONObject()
            .put("model", SolverPrefs.MODEL)
            .put("messages", messages)
            .put("stream", false)
            .put("temperature", 0.2)
            .put("max_tokens", maxTokens(effort, detailed))
            // DeepSeek 2026-12：none 关闭思考；low/high/max 开启思考并控制强度
            .put("reasoning_effort", effort)
        if (webSearch) {
            // DeepSeek 服务端联网工具：关闭思考时普通联网搜索；开启思考时自动升级为深度思考搜索。
            // 注意：不声明 tool_choice（文档不允许强制调用服务端搜索工具）。
            body.put(
                "tools",
                JSONArray()
                    .put(JSONObject().put("type", "deepseek_web_search"))
                    .put(JSONObject().put("type", "deepseek_read_url"))
            )
        }
        return body.toString()
    }

    /**
     * 第二次轻量调用：主答案没有给出可用点击标记时，专门让模型判断「整屏是否只有一道选择/判断题，应点哪里」。
     * 关闭思考、不带联网工具，尽量快；max_tokens 只需几百。
     */
    fun buildDetectJson(jpegBase64: String, answerText: String): String {
        val content = JSONArray()
            .put(JSONObject().put("type", "text").put("text", SolverPrompt.clickDetectorUser(answerText)))
            .put(
                JSONObject().put("type", "image_url").put(
                    "image_url",
                    JSONObject()
                        .put("url", "data:image/jpeg;base64,$jpegBase64")
                        .put("detail", "high")
                )
            )
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", SolverPrompt.CLICK_DETECTOR_SYSTEM))
            .put(JSONObject().put("role", "user").put("content", content))
        return JSONObject()
            .put("model", SolverPrefs.MODEL)
            .put("messages", messages)
            .put("stream", false)
            .put("temperature", 0.0)
            .put("max_tokens", 300)
            .put("reasoning_effort", "none")
            .toString()
    }
}

/**
 * DeepSeek 视觉搜题客户端。模型固定 deepseek-flash（支持截图、服务端联网搜索与思考强度）。
 * @param debugMock 仅 debug 包为 true：API Key 以 `sk-kcbtest` 开头时返回固定模拟答案（用于验证自动点击链路，release 包恒为 false）。
 */
class SolverClient(private val debugMock: Boolean = false) {

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(40, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .callTimeout(210, TimeUnit.SECONDS)
        .build()

    /**
     * 上传 JPEG 截图并返回清洗后的最简答案 + 自动点击目标。
     * @param onStage 网络阶段提示（会在 IO 线程回调）
     */
    suspend fun solve(
        jpeg: ByteArray,
        apiKey: String,
        thinking: String,
        webSearch: Boolean,
        detailed: Boolean = false,
        onStage: (String) -> Unit = {}
    ): SolverAnswer {
        val key = apiKey.trim()
        if (key.isEmpty()) throw SolverException("未填写 DeepSeek API Key，请先到设置里填写")
        if (jpeg.isEmpty()) throw SolverException("截图内容为空，请重试")

        // 仅 debug 包的模拟答案：验证「选择题自动点击」整条链路（不发送网络请求）
        if (debugMock && key.startsWith("sk-kcbtest")) {
            onStage("调试模拟：AI 正在思考…")
            kotlinx.coroutines.delay(450)
            return when {
                key.contains("jhoriz") -> SolverAnswer(
                    display = "1.对 2.错",
                    clickGroups = listOf(listOf("对"), listOf("错"))
                )
                key.contains("symbolx") -> SolverAnswer(
                    display = "9.错",
                    clickGroups = listOf(listOf("错")),
                    clickNumbers = listOf("9")
                )
                key.contains("symbol") -> SolverAnswer(
                    display = "9.对",
                    clickGroups = listOf(listOf("对")),
                    clickNumbers = listOf("9")
                )
                key.contains("horiz") -> SolverAnswer(
                    display = "1.B 2.A",
                    clickGroups = listOf(listOf("B"), listOf("A"))
                )
                key.contains("partial") -> SolverAnswer(
                    display = "15.ACD",
                    clickGroups = listOf(listOf("A", "C", "D")),
                    clickNumbers = listOf("15")
                )
                key.contains("mixed") -> SolverAnswer(
                    display = "9.D\n10. 简述数字签名的基本流程（略）\n11.BCD 12.ACD",
                    clickGroups = listOf(listOf("D"), listOf("B", "C", "D"), listOf("A", "C", "D")),
                    clickNumbers = listOf("9", "11", "12")
                )
                key.contains("learn") -> SolverAnswer(
                    display = "3.D 4.C",
                    clickGroups = listOf(listOf("D"), listOf("C"))
                )
                key.contains("long") -> SolverAnswer(
                    display = "1. 这是一段用于测试长答案滚动的调试文本：牛顿第一定律又称惯性定律，一切物体在没有受到外力作用的时候，总保持静止状态或匀速直线运动状态。\n" +
                        "2. 惯性的大小只与物体的质量有关，与速度无关；质量越大，惯性越大。\n" +
                        "3. 力不是维持物体运动的原因，而是改变物体运动状态的原因。\n" +
                        "4. 以上内容仅用于验证横幅与极简答案窗在长文本时能否正常滚动显示，不代表真实题目答案。",
                    clickGroups = emptyList()
                )
                key.contains("judge") -> SolverAnswer(display = "1.对", clickGroups = listOf(listOf("对")))
                key.contains("multiq") -> SolverAnswer(
                    display = "1.A 2.C 3.对",
                    clickGroups = listOf(listOf("A"), listOf("C"), listOf("对"))
                )
                key.contains("multi") -> SolverAnswer(display = "1.AC", clickGroups = listOf(listOf("A", "C")))
                key.contains("none") -> SolverAnswer(display = "1. 42", clickGroups = emptyList())
                detailed -> SolverAnswer(
                    display = "1.A\n\n" +
                        "1. 牛顿第一定律指出：一切物体在不受外力作用时，总保持静止状态或匀速直线运动状态，因此 A 正确。\n" +
                        "2. B 欧姆定律描述电流与电压、电阻的关系；C 光合作用是植物制造有机物的过程；D 勾股定理是直角三角形边长关系，均与题干不符。",
                    clickGroups = listOf(listOf("A"))
                )
                else -> SolverAnswer(display = "1.A", clickGroups = listOf(listOf("A")))
            }
        }

        val base64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
        val payload = SolverRequestBuilder.buildJson(base64, thinking, webSearch, detailed)
        val request = Request.Builder()
            .url(SolverPrefs.ENDPOINT)
            .header("Authorization", "Bearer $key")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        onStage(if (webSearch) "AI 正在思考 / 联网核对…" else "AI 正在看图作答…")

        val response: Response = try {
            http.newCall(request).await()
        } catch (e: SocketTimeoutException) {
            throw SolverException("请求超时，请重试；可降低思考强度或关闭联网搜索")
        } catch (e: UnknownHostException) {
            throw SolverException("网络不可用，请检查网络后重试")
        } catch (e: IOException) {
            throw SolverException("网络异常，请重试（${e.message?.take(32) ?: "连接失败"}）")
        }

        response.use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw SolverException(friendlyHttpError(resp.code, raw))
            }
            return SolverResponseParser.parse(raw, detailed)
        }
    }

    /**
     * 第二次轻量定位（仅在主答案没有给出可用点击目标、且自动点击/无障碍已开启时调用）：
     * 找出截屏里所有可辨认的选择题/判断题（可与填空/简答混合）及要点击的字母或对/错。
     * 任何失败都返回空结果（不打断主答案显示）。
     */
    suspend fun detectClickTargets(jpeg: ByteArray, apiKey: String, answerText: String): ClickAnswer {
        val key = apiKey.trim()
        if (key.isEmpty() || jpeg.isEmpty()) return ClickAnswer()
        if (debugMock && key.startsWith("sk-kcbtest")) return ClickAnswer()
        return try {
            val base64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
            val request = Request.Builder()
                .url(SolverPrefs.ENDPOINT)
                .header("Authorization", "Bearer $key")
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .post(
                    SolverRequestBuilder.buildDetectJson(base64, answerText)
                        .toRequestBody("application/json; charset=utf-8".toMediaType())
                )
                .build()
            val response = http.newCall(request).await()
            response.use { resp ->
                if (!resp.isSuccessful) return ClickAnswer()
                val raw = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull() ?: return ClickAnswer()
                val choices = json.optJSONArray("choices") ?: return ClickAnswer()
                val content = choices.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
                SolverResponseParser.parseClickAnswer(content)
            }
        } catch (e: Exception) {
            android.util.Log.w("KcbSolver", "detectClickTargets failed: ${e.message}")
            ClickAnswer()
        }
    }

    private fun friendlyHttpError(code: Int, body: String): String {
        val message = runCatching { JSONObject(body).optJSONObject("error")?.optString("message").orEmpty() }
            .getOrDefault("")
        return when (code) {
            401 -> "API Key 无效，请到设置里检查 DeepSeek 密钥"
            402 -> "DeepSeek 账户余额不足，请充值后重试"
            429 -> "请求太频繁，请稍后重试"
            400 -> {
                if (body.contains("Content Exists Risk", ignoreCase = true)) "截图内容被安全策略拦截，请换一张"
                else "请求被拒绝：${message.take(70).ifEmpty { "参数或图片不受支持" }}"
            }
            in 500..599 -> "DeepSeek 服务繁忙（$code），请稍后重试"
            else -> "请求失败（$code）：${message.take(70).ifEmpty { "请稍后重试" }}"
        }
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { runCatching { cancel() } }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) cont.resume(response) else runCatching { response.close() }
            }
        })
    }
}

/**
 * 解析 DeepSeek Chat Completions 响应：
 *  - 只取最终答案 content（忽略 reasoning_content / 工具调用块）；
 *  - 提取隐藏的 @@CLICK 自动点击标记（支持选择题字母、多选、判断题对/错）；
 *  - 没给标记时用宽松兜底：`A`、`1.A`、`1.AB`、`A、C`、`1.对`、`A. 选项` 等；
 *  - 整屏答案形如 `1.A 2.B`（多题）不自动点，避免把第 2 题点到第 1 题。
 */
object SolverResponseParser {
    private val CLICK_MARK = Regex("@@CLICK\\s*(\\{.*?\\})\\s*@@", RegexOption.DOT_MATCHES_ALL)
    private val FENCE = Regex("```[a-zA-Z]*\\s*|```")
    private val QUESTION_PREFIX = Regex(
        "^(?:第\\s*\\d{1,2}\\s*题\\s*[.、．:：]?|[（(]?\\d{1,2}\\s*[)）.、．:：]\\s*|\\d{1,2}\\s+)"
    )

    /**
     * 带题号的答案（简略模式兜底）：如 "1.A 2.B 3.对"、"1.AB"、"1、A、C"、"1.A 牛顿第一定律"。
     * 每题一组；同一题号重复出现会合并；多题按题号出现顺序映射到屏幕从上到下的题目。
     */
    private val NUMBERED_GROUP = Regex(
        "(?:^|[\\s,，;；。、])(?:第\\s*)?[（(]?(\\d{1,2})[)）]?\\s*(?:题\\s*)?[.、．:：)]\\s*((?:[A-F](?:[\\s,，、/和与或&+\\-]*[A-F])*)|对|错|正确|错误|√|×|✓|✗)",
        RegexOption.IGNORE_CASE
    )
    private val LETTER_GROUP_PREFIX = Regex(
        "^[\\s（(]*([A-F](?:[\\s,，、/和与或&+\\-]*[A-F])*)(?=$|[)）.、．:：\\s])",
        RegexOption.IGNORE_CASE
    )

    /**
     * @param detailed 详细模式：答案里带解析/步骤，不再用宽松文本兜底猜选项（避免把解析里的字母当成答案）；
     *                 点击目标只信 @@CLICK 标记，必要时服务会再调用第二次轻量定位。
     */
    fun parse(raw: String, detailed: Boolean = false): SolverAnswer {
        val json = try {
            JSONObject(raw)
        } catch (e: Exception) {
            throw SolverException("AI 返回格式异常，请重试")
        }
        val choices = json.optJSONArray("choices")
        if (choices == null || choices.length() == 0) {
            val msg = json.optJSONObject("error")?.optString("message").orEmpty()
            throw SolverException(if (msg.isNotEmpty()) "AI 出错：${msg.take(60)}" else "AI 未返回答案，请重试")
        }
        val choice = choices.optJSONObject(0) ?: throw SolverException("AI 未返回答案，请重试")
        val message = choice.optJSONObject("message")
        val content = message?.optString("content")?.trim().orEmpty()
        if (content.isEmpty()) {
            val finish = choice.optString("finish_reason")
            throw SolverException(
                when (finish) {
                    "length" -> "思考过长被截断，请降低思考强度后重试"
                    "content_filter" -> "截图内容被安全策略拦截"
                    "insufficient_system_resource" -> "DeepSeek 服务繁忙，请稍后重试"
                    else -> "AI 未返回答案，请重试"
                }
            )
        }
        // 1) 隐藏的自动点击元数据（用户不可见；支持多题 groups + 题号 q；混合题型只列选择/判断题）
        val clickPlan = extractClickAnswer(content)
        var groups = clickPlan.groups
        var numbers = clickPlan.numbers
        // 2) 给用户看的答案（clean 会去掉 @@CLICK 行、Markdown、标题、前缀等；详细模式保留更多内容）
        val cleaned = AnswerFormat.clean(content, if (detailed) 1600 else 620)
        if (cleaned.isEmpty()) throw SolverException("AI 未返回有效答案，请重试")

        // 3) 简略模式且模型没写 @@CLICK 时，用宽松文本兜底（多题 "1.A 2.B" 也会按题分组）
        if (groups.isEmpty() && !content.contains("@@CLICK") && !detailed) {
            groups = fallbackClickGroups(cleaned)
            numbers = emptyList()
        }
        // 4) 题号：优先用模型在 groups 里显式给的 q；没有就尝试从答案文本提取
        //（混合题型如 "9.D 11.BCD 12.ACD" 会跳过填空/简答的题号；对不上则退回按顺序/题块映射）
        val finalNumbers = when {
            groups.isEmpty() -> emptyList()
            numbers.size == groups.size && numbers.any { it.isNotBlank() } -> numbers
            else -> answerQuestionNumbers(cleaned, groups.size)
        }
        return SolverAnswer(cleaned, groups, finalNumbers)
    }

    /** 解析第二次轻量定位的 content（可能带代码块/前后说明）；返回按题分组的点击目标。 */
    fun parseClickGroups(content: String): List<List<String>> = parseClickAnswer(content).groups

    /** 解析第二次轻量定位的 content：groups + 题号（q）。 */
    fun parseClickAnswer(content: String): ClickAnswer {
        val text = content.trim()
        if (text.isEmpty()) return ClickAnswer()
        val unfenced = text.replace(FENCE, "").trim()
        val start = unfenced.indexOf('{')
        val end = unfenced.lastIndexOf('}')
        if (start >= 0 && end > start) {
            val obj = runCatching { JSONObject(unfenced.substring(start, end + 1)) }.getOrNull()
            if (obj != null) {
                val kind = obj.optString("kind", "").lowercase()
                if (kind == "none") return ClickAnswer()
                val plan = planFromJson(obj)
                if (plan.groups.isNotEmpty()) {
                    val nums = if (plan.numbers.size == plan.groups.size && plan.numbers.any { it.isNotBlank() }) {
                        plan.numbers
                    } else {
                        answerQuestionNumbers(unfenced, plan.groups.size)
                    }
                    return ClickAnswer(plan.groups, nums)
                }
            }
        }
        val groups = fallbackClickGroups(unfenced)
        return ClickAnswer(groups, if (groups.isEmpty()) emptyList() else answerQuestionNumbers(unfenced, groups.size))
    }

    /** 兼容旧调用：拍平第二次判断结果。 */
    fun parseClickDetection(content: String): List<String> =
        parseClickGroups(content).flatten().distinct()

    /** 提取 @@CLICK 的按题分组点击目标。 */
    fun extractClickGroups(content: String): List<List<String>> = extractClickAnswer(content).groups

    /** 提取 @@CLICK 的 groups 与题号 q。 */
    fun extractClickAnswer(content: String): ClickAnswer {
        val m = CLICK_MARK.find(content) ?: return ClickAnswer()
        return try {
            val obj = JSONObject(m.groupValues[1])
            val kind = obj.optString("kind", "").lowercase()
            if (kind == "none") return ClickAnswer()
            planFromJson(obj)
        } catch (e: Exception) {
            ClickAnswer()
        }
    }

    /** 兼容旧调用：拍平 @@CLICK 目标。 */
    fun extractClickTargets(content: String): List<String> =
        extractClickGroups(content).flatten().distinct()

    /**
     * 从给用户看的答案里提取「题号」序列，用于多题自动点击按题号精确对应题块。
     * 例如答案 "9.D 10.C" / "11.BCD 12.ACD" → ["9", "10"] / ["11","12"]；
     * 详细模式只在最前面的答案速览里取前 count 个（解析里重新从 1 编号不会影响）。
     * 提取不到或数量与 groups 不一致时返回空，调用方退回按顺序/题块映射。
     */
    fun answerQuestionNumbers(display: String, count: Int): List<String> {
        if (count <= 0) return emptyList()
        val nums = ArrayList<String>()
        for (m in NUMBERED_GROUP.findAll(display)) {
            val n = m.groupValues[1]
            nums.add(n)
            if (nums.size == count) break
        }
        return if (nums.size == count) nums else emptyList()
    }

    /** 解析一次点击 JSON（@@CLICK 或第二次定位）：groups/answers + 每题 q 题号。 */
    private fun planFromJson(obj: JSONObject): ClickAnswer {
        if (obj.optString("kind", "").lowercase() == "none") return ClickAnswer()
        if (obj.has("choice") && !obj.optBoolean("choice", false)) return ClickAnswer()
        val gs = groupsFromJson(obj)
        if (gs.isEmpty()) return ClickAnswer()
        return ClickAnswer(gs, numbersFromJson(obj, gs.size))
    }

    /**
     * 提取每组的题号 q：支持 groups 为对象数组 {"q":9,"answers":[...]}，
     * 也支持 answers 嵌套对象数组；q 可为数字、"9" 或 null（null 用空串占位）。
     * 仅当题号数组与 groups 数量一致且至少有一个非空 q 时返回（其余情况返回空，调用方再从答案文本提取）。
     */
    private fun numbersFromJson(obj: JSONObject, expected: Int): List<String> {
        if (expected <= 0) return emptyList()
        for (key in listOf("groups", "answers", "targets", "letters")) {
            val arr = obj.optJSONArray(key) ?: continue
            if (arr.length() != expected) continue
            val nums = ArrayList<String>()
            var has = false
            for (i in 0 until arr.length()) {
                val item = arr.opt(i)
                val raw = if (item is JSONObject) {
                    item.optString("q", item.optString("number", "")).trim()
                } else {
                    ""
                }
                if (raw.isEmpty() || raw.equals("null", ignoreCase = true)) {
                    nums.add("")
                } else {
                    has = true
                    nums.add(raw.toIntOrNull()?.toString() ?: raw)
                }
            }
            if (has) return nums
        }
        return emptyList()
    }

    private fun groupsFromJson(obj: JSONObject): List<List<String>> {
        // 新格式：groups = [["A"], ["C"], ["对"]]（一题一组）
        val groupsArr = obj.optJSONArray("groups")
        if (groupsArr != null) {
            val out = ArrayList<List<String>>()
            for (i in 0 until groupsArr.length()) {
                val item = groupsArr.opt(i)
                val toks = tokensOf(item)
                if (toks.isNotEmpty()) out.add(toks)
            }
            if (out.isNotEmpty()) return out
        }
        // 兼容：answers 里直接放嵌套数组 [["A"],["C"]]
        for (key in listOf("answers", "targets", "letters")) {
            val arr = obj.optJSONArray(key) ?: continue
            var nested = false
            for (i in 0 until arr.length()) {
                val it = arr.opt(i)
                if (it is JSONArray || it is JSONObject) {
                    nested = true
                    break
                }
            }
            if (nested) {
                val out = ArrayList<List<String>>()
                for (i in 0 until arr.length()) {
                    val toks = tokensOf(arr.opt(i))
                    if (toks.isNotEmpty()) out.add(toks)
                }
                if (out.isNotEmpty()) return out
            }
        }
        // 旧格式：answers = ["A"] 或 ["A","C"] → 视为「同一道题」的一组（单选或多选）
        val flat = ArrayList<String>()
        var foundArray = false
        for (key in listOf("answers", "targets", "letters")) {
            val arr = obj.optJSONArray(key) ?: continue
            foundArray = true
            for (i in 0 until arr.length()) {
                for (token in normalizeClickToken(arr.optString(i, ""))) {
                    if (token !in flat && flat.size < 8) flat.add(token)
                }
            }
        }
        if (!foundArray) {
            for (key in listOf("answers", "answer", "targets", "letters", "letter")) {
                if (obj.has(key) && !obj.isNull(key)) {
                    for (token in normalizeClickToken(obj.optString(key, ""))) {
                        if (token !in flat && flat.size < 8) flat.add(token)
                    }
                }
            }
        }
        return if (flat.isEmpty()) emptyList() else listOf(flat)
    }

    private fun tokensOf(item: Any?): List<String> {
        val raw = ArrayList<String>()
        when (item) {
            is JSONArray -> for (i in 0 until item.length()) raw.add(item.optString(i, ""))
            is JSONObject -> for (key in listOf("answers", "targets", "letters", "answer", "letter")) {
                if (!item.has(key)) continue
                val v = item.opt(key)
                if (v is JSONArray) {
                    for (i in 0 until v.length()) raw.add(v.optString(i, ""))
                } else if (v != null && v != JSONObject.NULL) {
                    raw.add(item.optString(key, ""))
                }
            }
            is String -> raw.add(item)
        }
        val out = ArrayList<String>()
        for (s in raw) {
            for (token in normalizeClickToken(s)) {
                if (token !in out && out.size < 6) out.add(token)
            }
        }
        return out
    }

    /** 把单个 token 归一化为选项字母（A-F）或判断词（对/错）。 */
    fun normalizeClickToken(raw: String): List<String> {
        // 全角字母转半角（ＡＢ → AB）
        val text = buildString {
            for (ch in raw.trim()) {
                append(
                    when (ch) {
                        in 'Ａ'..'Ｚ' -> 'A' + (ch - 'Ａ')
                        in 'ａ'..'ｚ' -> 'a' + (ch - 'ａ')
                        else -> ch
                    }
                )
            }
        }.trim()
        if (text.isEmpty() || text.length > 60) return emptyList()
        val low = text.lowercase()
        // 判断题词（整词）；注意 TRUE/FALSE 含 A-F 字母，必须先判
        when (low) {
            "对", "正确", "√", "✓", "是", "true", "yes" -> return listOf("对")
            "错", "错误", "×", "✗", "否", "false", "no", "不对", "不正确" -> return listOf("错")
        }
        val up = text.uppercase()
        // 选择题：从形如 A / AC / A、C / A. 选项 / (A) 的 token 提取字母
        val m = LETTER_GROUP_PREFIX.find(up) ?: return emptyList()
        val out = ArrayList<String>()
        for (ch in m.groupValues[1]) {
            if (ch in 'A'..'F' && out.size < 6) out.add(ch.toString())
        }
        return out
    }

    /** 兼容旧调用：把按题分组拍平。 */
    fun fallbackClickTargets(cleaned: String): List<String> =
        fallbackClickGroups(cleaned).flatten().distinct()

    /**
     * 没给 @@CLICK 时的宽松兜底（只用于简略模式）：
     *  - 带题号的答案按题号分组："1.A 2.B" → [[A],[B]]；"1.AB" → [[A,B]]；"1、A、C" → [[A,C]]；"1.对 2.错" → [[对],[错]]；
     *  - 无题号的 "A、C"/"对" 等 → 单组；
     *  - "1.A 牛顿第一定律" 这种带选项文字的也能识别 A。
     */
    fun fallbackClickGroups(cleaned: String): List<List<String>> {
        val raw = cleaned.trim()
        if (raw.isEmpty()) return emptyList()
        val normalized = normalizeFullWidth(raw)

        // 1) 带题号：按题号分组（多题支持）
        val map = LinkedHashMap<Int, MutableList<String>>()
        for (m in NUMBERED_GROUP.findAll(normalized)) {
            val num = m.groupValues[1].toIntOrNull() ?: continue
            val toks = normalizeClickToken(m.groupValues[2])
            if (toks.isEmpty()) continue
            val list = map.getOrPut(num) { ArrayList() }
            for (t in toks) if (t !in list && list.size < 6) list.add(t)
        }
        if (map.isNotEmpty()) {
            val groups = map.values.map { it.toList() }.filter { it.isNotEmpty() }
            if (groups.isNotEmpty()) return groups
        }

        // 2) 无题号：整段只按「一道题」解析
        var rest = normalized
        val pm = QUESTION_PREFIX.find(rest)
        if (pm != null) rest = rest.substring(pm.range.last + 1).trim()
        if (rest.isEmpty()) return emptyList()
        rest = rest.trimEnd('。', '.', '；', ';', '，', ',', '！', '!')

        // 整句是「对/正确/√/错/错误/×」等 → 判断题
        val judge = normalizeJudgeWord(rest)
        if (judge != null) return listOf(listOf(judge))

        // 选择题字母（允许 A、C / A,C / A C / AB / A. 选项内容 / A 选项内容）
        val m = LETTER_GROUP_PREFIX.find(rest) ?: return emptyList()
        val letters = m.groupValues[1].filter { it in 'A'..'F' }.map { it.toString() }.distinct()
        return if (letters.isEmpty()) emptyList() else listOf(letters.take(6))
    }

    private fun normalizeFullWidth(raw: String): String = buildString {
        for (ch in raw) {
            append(
                when (ch) {
                    in 'Ａ'..'Ｚ' -> 'A' + (ch - 'Ａ')
                    in 'ａ'..'ｚ' -> 'a' + (ch - 'ａ')
                    else -> ch
                }
            )
        }
    }

    private fun normalizeJudgeWord(text: String): String? {
        val t = text.trim().trim('。', '.', '；', ';', '，', ',', '！', '!').lowercase()
        if (t.isEmpty() || t.length > 12) return null
        return when {
            t == "对" || t == "正确" || t == "√" || t == "✓" || t == "是" || t == "true" || t == "yes" -> "对"
            t == "错" || t == "错误" || t == "×" || t == "✗" || t == "否" || t == "false" || t == "no" ||
                t == "不对" || t == "不正确" -> "错"
            else -> null
        }
    }
}
