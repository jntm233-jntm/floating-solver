package com.jntm233.solver

import com.jntm233.solver.update.UpdateParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateParserTest {
    private val json = """
        {
          "tag_name": "v1.2.0",
          "name": "v1.2.0",
          "body": "1. 新增检查更新\n2. 界面优化",
          "html_url": "https://github.com/jntm233-jntm/floating-solver/releases/tag/v1.2.0",
          "assets": [
            {"name": "floating-solver-v1.2.0-debug.apk", "browser_download_url": "https://example.com/debug.apk", "size": 12000000},
            {"name": "floating-solver-v1.2.0-release.apk", "browser_download_url": "https://example.com/release.apk", "size": 9000000},
            {"name": "latest.json", "browser_download_url": "https://example.com/latest.json", "size": 300}
          ]
        }
    """.trimIndent()

    @Test fun picksReleaseApkAndParsesVersionNotes() {
        val info = UpdateParser.parseLatest(json)
        assertNotNull(info)
        assertEquals("1.2.0", info!!.versionName)
        assertEquals("https://example.com/release.apk", info.apkUrl)
        assertEquals(9000000L, info.apkSize)
        assertTrue(info.notes.contains("新增检查更新"))
    }

    @Test fun newerVersionComparisonWorksForOneTwoAndThreeParts() {
        assertTrue(UpdateParser.isNewer("1.0.1", "1.0.0"))
        assertTrue(UpdateParser.isNewer("v1.1", "1.0.9"))
        assertTrue(UpdateParser.isNewer("2.0.0", "1.99.99"))
        assertFalse(UpdateParser.isNewer("1.0.0", "1.0.0"))
        assertFalse(UpdateParser.isNewer("v1.0.0", "1.0"))
        assertFalse(UpdateParser.isNewer("0.9.9", "1.0.0"))
        assertFalse(UpdateParser.isNewer("not-a-version", "1.0.0"))
    }

    @Test fun missingApkAssetReturnsNullInsteadOfCrashing() {
        assertNull(UpdateParser.parseLatest("""{"tag_name":"v2.0.0","assets":[{"name":"notes.txt","browser_download_url":"https://example.com/a.txt"}]}"""))
        assertNull(UpdateParser.parseLatest("""{"tag_name":"v2.0.0","assets":[{"name":"app-debug.apk","browser_download_url":"https://example.com/debug.apk"}]}"""))
    }
}
