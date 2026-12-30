package com.jntm233.solver

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 悬浮窗搜题：提示词/请求组织/输出清洗的单元测试（不联网）。 */
class SolverFeatureTest {

    @Test
    fun requestUsesDeepSeekFlashVisionWithReasoningAndWebTools() {
        val json = JSONObject(
            SolverRequestBuilder.buildJson("AAAA", SolverPrefs.THINKING_LOW, webSearch = true)
        )
        assertEquals("deepseek-flash", json.getString("model"))
        assertEquals("low", json.getString("reasoning_effort"))
        assertEquals(false, json.getBoolean("stream"))
        assertEquals(4096, json.getInt("max_tokens"))

        val messages = json.getJSONArray("messages")
        assertEquals(2, messages.length())
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        val user = messages.getJSONObject(1)
        assertEquals("user", user.getString("role"))
        val content = user.getJSONArray("content")
        assertEquals(2, content.length())
        assertEquals("text", content.getJSONObject(0).getString("type"))
        val image = content.getJSONObject(1)
        assertEquals("image_url", image.getString("type"))
        assertEquals("data:image/jpeg;base64,AAAA", image.getJSONObject("image_url").getString("url"))
        assertEquals("high", image.getJSONObject("image_url").getString("detail"))

        val tools = json.getJSONArray("tools")
        assertEquals(2, tools.length())
        assertEquals("deepseek_web_search", tools.getJSONObject(0).getString("type"))
        assertEquals("deepseek_read_url", tools.getJSONObject(1).getString("type"))
        // 文档不允许强制 tool_choice：请求里不应出现
        assertFalse(json.has("tool_choice"))
    }

    @Test
    fun requestDisablesWebSearchAndThinkingWhenOff() {
        val json = JSONObject(
            SolverRequestBuilder.buildJson("BBBB", SolverPrefs.THINKING_OFF, webSearch = false)
        )
        assertEquals("none", json.getString("reasoning_effort"))
        assertEquals(800, json.getInt("max_tokens"))
        assertFalse(json.has("tools"))
        // 思考关闭时不需要把 reasoning_content 当作答案，提示词仍要求只输出最终答案
        val system = json.getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue(system.contains("只输出答案"))
    }

    @Test
    fun thinkingStrengthMapsToExpectedEffortAndTokenBudget() {
        assertEquals("max", JSONObject(SolverRequestBuilder.buildJson("x", SolverPrefs.THINKING_MAX, true)).getString("reasoning_effort"))
        assertEquals(8192, SolverRequestBuilder.maxTokens(SolverPrefs.THINKING_HIGH))
        assertEquals(16384, SolverRequestBuilder.maxTokens(SolverPrefs.THINKING_MAX))
        assertTrue(SolverRequestBuilder.maxTokens(SolverPrefs.THINKING_MAX) > SolverRequestBuilder.maxTokens(SolverPrefs.THINKING_LOW))
    }

    @Test
    fun cleanerStripsMarkdownHeadingsBoldAndAnswerPrefix() {
        val raw = """
            ## 答案
            **1.** A   **2.** B
            答案：3.C
            ```
            解析：略
            ```
        """.trimIndent()
        val cleaned = AnswerFormat.clean(raw)
        assertFalse(cleaned.contains("##"))
        assertFalse(cleaned.contains("**"))
        assertFalse(cleaned.contains("答案："))
        assertTrue(cleaned.contains("1. A 2. B"))
        assertTrue(cleaned.contains("3.C"))
    }

    @Test
    fun cleanerKeepsShortAnswerCompactAndPlain() {
        val raw = "**1.** 2.5 m/s   **2.** 增大\n\n\n\n3. 略"
        val cleaned = AnswerFormat.clean(raw)
        assertEquals("1. 2.5 m/s 2. 增大\n\n3. 略", cleaned)
        assertFalse(cleaned.contains("#"))
    }

    @Test
    fun cleanerTruncatesOverlongOutput() {
        val raw = (1..200).joinToString("\n") { "$it. 这是一个比较长的答案内容" }
        val cleaned = AnswerFormat.clean(raw, maxChars = 300)
        assertTrue(cleaned.length <= 301)
        assertTrue(cleaned.endsWith("…"))
    }

    @Test
    fun emptyOutputStaysEmpty() {
        assertEquals("", AnswerFormat.clean("   \n  "))
    }

    @Test
    fun parserReturnsOnlyFinalContentAndIgnoresReasoning() {
        val raw = """
            {"choices":[{"finish_reason":"stop","message":{
              "role":"assistant",
              "reasoning_content":"这是内部思考，不应显示",
              "content":"**1.** A  **2.** B\n**3.** C"
            }}]}
        """.trimIndent()
        val answer = SolverResponseParser.parse(raw)
        assertEquals("1. A 2. B\n3. C", answer.display)
        // 简略模式没给 @@CLICK 时，带题号的答案按题分组兜底（现支持多题）
        assertEquals(listOf(listOf("A"), listOf("B"), listOf("C")), answer.clickGroups)
        assertFalse(answer.display.contains("内部思考"))
    }

    @Test
    fun parserMapsTruncatedReasoningToFriendlyError() {
        val raw = """{"choices":[{"finish_reason":"length","message":{"role":"assistant","content":""}}]}"""
        try {
            SolverResponseParser.parse(raw)
            throw AssertionError("expected SolverException")
        } catch (e: SolverException) {
            assertTrue(e.message!!.contains("思考过长"))
        }
    }

    @Test
    fun parserSurfacesApiErrorMessage() {
        val raw = """{"error":{"message":"Authentication Fails, Your api key is invalid","type":"authentication_error"}}"""
        try {
            SolverResponseParser.parse(raw)
            throw AssertionError("expected SolverException")
        } catch (e: SolverException) {
            assertTrue(e.message!!.contains("API Key") || e.message!!.contains("Authentication") || e.message!!.contains("出错"))
        }
    }

    @Test
    fun parserExtractsChoiceClickLettersAndHidesMarker() {
        val raw = """
            {"choices":[{"finish_reason":"stop","message":{"role":"assistant",
            "content":"1.A\n@@CLICK {\"choice\":true,\"answers\":[\"A\"]}@@"}}]}
        """.trimIndent()
        val answer = SolverResponseParser.parse(raw)
        assertEquals("1.A", answer.display)
        assertEquals(listOf("A"), answer.clickLetters)
        assertFalse(answer.display.contains("@@CLICK"))
        assertFalse(answer.display.contains("choice"))
    }

    @Test
    fun parserSupportsMultipleChoiceLetters() {
        val raw = """
            {"choices":[{"finish_reason":"stop","message":{"role":"assistant",
            "content":"1.AC\n@@CLICK {\"choice\":true,\"answers\":[\"AC\"]}@@"}}]}
        """.trimIndent()
        val answer = SolverResponseParser.parse(raw)
        assertEquals("1.AC", answer.display)
        assertEquals(listOf("A", "C"), answer.clickLetters)
    }

    @Test
    fun parserDoesNotClickWhenModelSaysNotChoice() {
        val raw = """
            {"choices":[{"finish_reason":"stop","message":{"role":"assistant",
            "content":"1. 42\n2. 牛顿第二定律\n@@CLICK {\"choice\":false}@@"}}]}
        """.trimIndent()
        val answer = SolverResponseParser.parse(raw)
        assertEquals("1. 42\n2. 牛顿第二定律", answer.display)
        assertTrue(answer.clickLetters.isEmpty())
    }

    @Test
    fun parserFallsBackToSingleLetterAnswerWhenMarkerMissing() {
        val raw = """{"choices":[{"finish_reason":"stop","message":{"content":"1.B"}}]}"""
        val answer = SolverResponseParser.parse(raw)
        assertEquals("1.B", answer.display)
        assertEquals(listOf("B"), answer.clickLetters)
    }

    @Test
    fun parserFallsBackToMultiQuestionGroupsWithoutMarker() {
        val raw = """{"choices":[{"finish_reason":"stop","message":{"content":"1.A 2.B"}}]}"""
        val answer = SolverResponseParser.parse(raw)
        assertEquals("1.A 2.B", answer.display)
        assertEquals(listOf(listOf("A"), listOf("B")), answer.clickGroups)
        assertEquals(listOf("A", "B"), answer.clickLetters)
    }

    @Test
    fun parserHandlesChineseListSeparatorsForMultiSelect() {
        val raw = """{"choices":[{"finish_reason":"stop","message":{"content":"1、A、C"}}]}"""
        val answer = SolverResponseParser.parse(raw)
        assertEquals("1、A、C", answer.display)
        assertEquals(listOf("A", "C"), answer.clickLetters)
    }

    @Test
    fun parserAcceptsChoiceWithTrailingOptionText() {
        val raw = """{"choices":[{"finish_reason":"stop","message":{"content":"1.A 牛顿第一定律"}}]}"""
        val answer = SolverResponseParser.parse(raw)
        assertEquals("1.A 牛顿第一定律", answer.display)
        assertEquals(listOf("A"), answer.clickLetters)
    }

    @Test
    fun parserSupportsJudgeQuestionsAndMarker() {
        val raw = """{"choices":[{"finish_reason":"stop","message":{"content":"1.对\n@@CLICK {\"choice\":true,\"answers\":[\"对\"]}@@"}}]}"""
        val answer = SolverResponseParser.parse(raw)
        assertEquals("1.对", answer.display)
        assertEquals(listOf("对"), answer.clickLetters)
    }

    @Test
    fun parserFallsBackToJudgeWordsWithoutMarker() {
        val raw = """{"choices":[{"finish_reason":"stop","message":{"content":"1.错误"}}]}"""
        val answer = SolverResponseParser.parse(raw)
        assertEquals("1.错误", answer.display)
        assertEquals(listOf("错"), answer.clickLetters)
    }

    @Test
    fun detectParserReadsChoiceJudgeAndNone() {
        assertEquals(listOf("B"), SolverResponseParser.parseClickDetection("""{"choice":true,"answers":["B"]}"""))
        assertEquals(listOf("对"), SolverResponseParser.parseClickDetection("""{"choice":true,"answers":["对"]}"""))
        assertTrue(SolverResponseParser.parseClickDetection("""{"choice":false}""").isEmpty())
        assertTrue(SolverResponseParser.parseClickDetection("""{"choice":false,"answers":["A"]}""").isEmpty())
        // 带代码块/说明文字也要能解析
        assertEquals(listOf("A", "C"), SolverResponseParser.parseClickDetection("```json\n{\"choice\":true,\"answers\":[\"AC\"]}\n```"))
    }

    @Test
    fun detectRequestIsFastJsonVisionCallWithoutWebTools() {
        val json = JSONObject(SolverRequestBuilder.buildDetectJson("CCCC", "1.A"))
        assertEquals("deepseek-flash", json.getString("model"))
        assertEquals("none", json.getString("reasoning_effort"))
        assertEquals(300, json.getInt("max_tokens"))
        assertFalse(json.has("tools"))
        val messages = json.getJSONArray("messages")
        assertEquals(2, messages.length())
        val content = messages.getJSONObject(1).getJSONArray("content")
        assertTrue(content.getJSONObject(0).getString("text").contains("1.A"))
        assertEquals(
            "data:image/jpeg;base64,CCCC",
            content.getJSONObject(1).getJSONObject("image_url").getString("url")
        )
    }

    @Test
    fun normalizerHandlesLettersJudgeAndFullWidth() {
        assertEquals(listOf("A", "C"), SolverResponseParser.normalizeClickToken("A、C"))
        assertEquals(listOf("A", "B"), SolverResponseParser.normalizeClickToken("ＡＢ"))
        assertEquals(listOf("对"), SolverResponseParser.normalizeClickToken("正确"))
        assertEquals(listOf("错"), SolverResponseParser.normalizeClickToken("错误"))
        assertEquals(listOf("B"), SolverResponseParser.normalizeClickToken("B. 错误"))
    }

    @Test
    fun parserExtractsMultiQuestionGroupsFromMarker() {
        val raw = """{"choices":[{"finish_reason":"stop","message":{"content":"1.对 2.C 3.A\n@@CLICK {\"choice\":true,\"groups\":[[\"对\"],[\"C\"],[\"A\"]]}@@"}}]}"""
        val answer = SolverResponseParser.parse(raw)
        assertEquals("1.对 2.C 3.A", answer.display)
        assertEquals(listOf(listOf("对"), listOf("C"), listOf("A")), answer.clickGroups)
    }

    @Test
    fun parserFallbackGroupsMultiQuestionIncludingJudgeAndMultiSelect() {
        assertEquals(
            listOf(listOf("对"), listOf("错"), listOf("A", "C")),
            SolverResponseParser.fallbackClickGroups("1.对 2.错 3.AC")
        )
        assertEquals(
            listOf(listOf("A"), listOf("C")),
            SolverResponseParser.fallbackClickGroups("1.A 2.C")
        )
        // 同一题的多选仍是同一组
        assertEquals(listOf(listOf("A", "C")), SolverResponseParser.fallbackClickGroups("1、A、C"))
    }

    @Test
    fun detectParserReadsMultiQuestionGroups() {
        assertEquals(
            listOf(listOf("A"), listOf("C"), listOf("对")),
            SolverResponseParser.parseClickGroups("""{"choice":true,"groups":[["A"],["C"],["对"]]}""")
        )
        // 旧格式 answers 数组 = 同一道题（多选）
        assertEquals(
            listOf(listOf("A", "C")),
            SolverResponseParser.parseClickGroups("""{"choice":true,"answers":["A","C"]}""")
        )
        // 嵌套 answers 也识别为多题
        assertEquals(
            listOf(listOf("A"), listOf("B")),
            SolverResponseParser.parseClickGroups("""{"choice":true,"answers":[["A"],["B"]]}""")
        )
        assertTrue(SolverResponseParser.parseClickGroups("""{"choice":false,"groups":[["A"],["B"]]}""").isEmpty())
    }

    @Test
    fun detailedRequestAsksForExplanationAndUsesBiggerBudget() {
        val json = JSONObject(
            SolverRequestBuilder.buildJson("DDDD", SolverPrefs.THINKING_OFF, webSearch = false, detailed = true)
        )
        assertEquals(1800, json.getInt("max_tokens"))
        val messages = json.getJSONArray("messages")
        val system = messages.getJSONObject(0).getString("content")
        val user = messages.getJSONObject(1).getJSONArray("content").getJSONObject(0).getString("text")
        assertTrue(system.contains("答案速览"))
        assertTrue(system.contains("解析"))
        assertTrue(system.contains("groups"))
        assertTrue(user.contains("解析"))
        // 简略模式保持原样（800 token）
        val brief = JSONObject(SolverRequestBuilder.buildJson("DDDD", SolverPrefs.THINKING_OFF, false))
        assertEquals(800, brief.getInt("max_tokens"))
        assertFalse(
            brief.getJSONArray("messages").getJSONObject(0).getString("content").contains("答案速览")
        )
    }

    @Test
    fun detailedParseKeepsExplanationAndDoesNotGuessFromExplanationText() {
        val detail = "1.A\n\n1. 牛顿第一定律指出物体在不受外力时保持静止或匀速直线运动，故 A 正确。\n2. B、C、D 均与题干不符。"
        val raw = JSONObject()
            .put(
                "choices",
                org.json.JSONArray().put(
                    JSONObject().put(
                        "finish_reason", "stop"
                    ).put(
                        "message",
                        JSONObject().put("role", "assistant").put("content", detail)
                    )
                )
            ).toString()
        val answer = SolverResponseParser.parse(raw, detailed = true)
        assertTrue(answer.display.contains("牛顿第一定律"))
        assertTrue(answer.display.contains("解析") || answer.display.contains("故 A 正确"))
        // 详细模式不靠解析里的 A/B/C/D 猜点击目标；需要 @@CLICK 或第二次轻量识别
        assertTrue(answer.clickGroups.isEmpty())
    }

    @Test
    fun answerQuestionNumbersMatchGroupsForAnchoredMultiQuestionClick() {
        assertEquals(listOf("9", "10"), SolverResponseParser.answerQuestionNumbers("9.D 10.C", 2))
        assertEquals(listOf("11", "12"), SolverResponseParser.answerQuestionNumbers("11.BCD 12.ACD", 2))
        assertEquals(listOf("3", "4"), SolverResponseParser.answerQuestionNumbers("3.D 4.C", 2))
        assertEquals(listOf("1", "2"), SolverResponseParser.answerQuestionNumbers("1.对 2.错", 2))
        // 详细模式：取最前面答案速览里的题号，不被后面的解析编号干扰
        assertEquals(
            listOf("11", "12"),
            SolverResponseParser.answerQuestionNumbers("11.BCD 12.ACD\n\n11. 数字签名可以保护……\n1. A 正确。", 2)
        )
        // 没有题号 / 数量不匹配 → 空，调用方退回按顺序/题块映射
        assertTrue(SolverResponseParser.answerQuestionNumbers("A、C", 1).isEmpty())
        assertTrue(SolverResponseParser.answerQuestionNumbers("9.D", 2).isEmpty())
    }

    @Test
    fun mixedQuestionTypesStillProduceChoiceClickGroupsWithQuestionNumbers() {
        // 9 单选、10 简答（跳过）、11/12 多选：选择题仍必须列入 groups 并带题号 q
        val content = "9.D 10. 简述数字签名的流程。 11.BCD 12.ACD\n" +
            "@@CLICK {\"choice\":true,\"groups\":[{\"q\":9,\"answers\":[\"D\"]},{\"q\":11,\"answers\":[\"B\",\"C\",\"D\"]},{\"q\":12,\"answers\":[\"A\",\"C\",\"D\"]}]}@@"
        val raw = JSONObject().put(
            "choices", JSONArray().put(
                JSONObject().put("finish_reason", "stop").put(
                    "message", JSONObject().put("role", "assistant").put("content", content)
                )
            )
        ).toString()
        val answer = SolverResponseParser.parse(raw)
        assertEquals(
            listOf(listOf("D"), listOf("B", "C", "D"), listOf("A", "C", "D")),
            answer.clickGroups
        )
        assertEquals(listOf("9", "11", "12"), answer.clickNumbers)
        assertFalse(answer.display.contains("@@CLICK"))

        // 兼容旧数组 groups（不带 q）：混合答案文本里只有选择题的题号能匹配，跳过简答题号
        val legacyContent = "9.D 10. 简述数字签名的流程。 11.BCD 12.ACD\n" +
            "@@CLICK {\"choice\":true,\"groups\":[[\"D\"],[\"B\",\"C\",\"D\"],[\"A\",\"C\",\"D\"]]}@@"
        val rawLegacy = JSONObject().put(
            "choices", JSONArray().put(
                JSONObject().put("finish_reason", "stop").put(
                    "message", JSONObject().put("role", "assistant").put("content", legacyContent)
                )
            )
        ).toString()
        val legacy = SolverResponseParser.parse(rawLegacy)
        assertEquals(
            listOf(listOf("D"), listOf("B", "C", "D"), listOf("A", "C", "D")),
            legacy.clickGroups
        )
        assertEquals(listOf("9", "11", "12"), legacy.clickNumbers)
    }

    @Test
    fun clickGroupsWithNullQFallBackToNumbersExtractedFromAnswerText() {
        val raw = JSONObject().put(
            "choices", JSONArray().put(
                JSONObject().put("finish_reason", "stop").put(
                    "message", JSONObject().put(
                        "role", "assistant").put(
                        "content", "7. 简述题答案略\n8.A\n@@CLICK {\"choice\":true,\"groups\":[{\"q\":null,\"answers\":[\"A\"]}]}@@"
                    )
                )
            )
        ).toString()
        val answer = SolverResponseParser.parse(raw)
        assertEquals(listOf(listOf("A")), answer.clickGroups)
        assertEquals(listOf("8"), answer.clickNumbers)
    }

    @Test
    fun detectorParsesNumberedObjectGroupsForMixedQuestions() {
        val plan = SolverResponseParser.parseClickAnswer(
            "```json\n{\"choice\":true,\"groups\":[{\"q\":9,\"answers\":[\"D\"]},{\"q\":11,\"answers\":[\"A\",\"C\"]}]}\n```"
        )
        assertEquals(listOf(listOf("D"), listOf("A", "C")), plan.groups)
        assertEquals(listOf("9", "11"), plan.numbers)
        // 也兼容旧的数组 groups
        assertEquals(listOf(listOf("A"), listOf("C")), SolverResponseParser.parseClickAnswer(
            """{"choice":true,"groups":[["A"],["C"]]}"""
        ).groups)
    }

    @Test
    fun promptsRequireClickingIdentifiableChoiceQuestionsInMixedScreens() {
        for (p in listOf(SolverPrompt.SYSTEM, SolverPrompt.SYSTEM_DETAILED, SolverPrompt.CLICK_DETECTOR_SYSTEM)) {
            assertTrue(p.contains("填空"))
            assertTrue(p.contains("却") || p.contains("不要因为") || p.contains("不因为") || p.contains("即使"))
            assertTrue(p.contains("\"q\""))
        }
        assertTrue(SolverPrompt.clickDetectorUser("9.D 10. 简述").contains("所有可点击的选择题/判断题"))
    }
}
