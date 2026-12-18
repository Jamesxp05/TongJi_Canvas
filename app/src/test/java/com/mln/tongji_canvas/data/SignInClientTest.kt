package com.mln.tongji_canvas.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignInClientTest {
    @Test
    fun acceptsValidUrlsWithAndWithoutTrailingSlash() {
        assertTrue(
            SignInClient.validTarget(
                "https://canvas.tongji.edu.cn/lms/mobile/forscan?courseCode=114529&rollCallToken=token_without_slash"
            )
        )
        assertTrue(
            SignInClient.validTarget(
                "https://canvas.tongji.edu.cn/lms/mobile/forscan/?courseCode=114529&rollCallToken=token_with_slash"
            )
        )
        assertTrue(
            SignInClient.validTarget(
                "  https://canvas.tongji.edu.cn/lms/mobile/forscan/?courseCode=114529&rollCallToken=token_trimmed \n"
            )
        )
    }

    @Test
    fun rejectsMalformedOrUnexpectedTargetUrls() {
        val invalidUrls = listOf(
            "http://canvas.tongji.edu.cn/lms/mobile/forscan?courseCode=114529&rollCallToken=token",
            "https://example.com/lms/mobile/forscan?courseCode=114529&rollCallToken=token",
            "https://canvas.tongji.edu.cn:8443/lms/mobile/forscan?courseCode=114529&rollCallToken=token",
            "https://user@canvas.tongji.edu.cn/lms/mobile/forscan?courseCode=114529&rollCallToken=token",
            "https://user:pass@canvas.tongji.edu.cn/lms/mobile/forscan?courseCode=114529&rollCallToken=token",
            "https://canvas.tongji.edu.cn/lms/mobile/forscan//?courseCode=114529&rollCallToken=token",
            "https://canvas.tongji.edu.cn/lms/mobile/forscan/extra?courseCode=114529&rollCallToken=token",
            "https://canvas.tongji.edu.cn/lms/mobile/forscan?rollCallToken=token",
            "https://canvas.tongji.edu.cn/lms/mobile/forscan?courseCode=%20%20&rollCallToken=token",
            "https://canvas.tongji.edu.cn/lms/mobile/forscan?courseCode=114529",
            "https://canvas.tongji.edu.cn/lms/mobile/forscan?courseCode=114529&rollCallToken=",
            "https://canvas.tongji.edu.cn/lms/mobile/forscan?courseCode=114529&courseCode=114530&rollCallToken=token",
            "https://canvas.tongji.edu.cn/lms/mobile/forscan?courseCode=114529&rollCallToken=t1&rollCallToken=t2"
        )

        invalidUrls.forEach { url ->
            assertFalse("Expected invalid target to be rejected: $url", SignInClient.validTarget(url))
        }
    }

    @Test
    fun buildsBrowserHeadersWithoutOkHttpUserAgent() {
        val target = SignInClient.parseTarget(
            "https://canvas.tongji.edu.cn/lms/mobile/forscan/?courseCode=114345&rollCallToken=token_val"
        )
        assertNotNull(target)

        val request = SignInClient.buildRequest(target!!, "cookie_val")
        val ua = request.header("User-Agent").orEmpty()
        assertTrue("Expected browser User-Agent, got: $ua", ua.startsWith("Mozilla/5.0"))
        assertFalse("Unexpected okhttp User-Agent: $ua", ua.contains("okhttp", ignoreCase = true))
        assertTrue(request.header("Accept").orEmpty().contains("text/html"))
        assertTrue(request.header("Accept-Language").orEmpty().startsWith("zh-CN"))
        assertEquals("no-cache", request.header("Cache-Control"))
        assertEquals("no-cache", request.header("Pragma"))
        assertEquals("1", request.header("Upgrade-Insecure-Requests"))
        assertEquals("_canvas_middle_session=cookie_val", request.header("Cookie"))
    }

    @Test
    fun classifiesQrExpiredWithoutYiCharacter() {
        val result = SignInClient.parseHtmlResult(
            html = "<div>签到课程：物理</div><div>签到失败：二维码过期,请重新扫码</div>",
            httpCode = 200,
            elapsedMs = 241L
        )

        assertEquals(SignStatus.QR_EXPIRED, result.status)
        assertEquals("二维码已过期，请重新扫码", result.message)
        assertEquals("物理", result.courseName)
    }

    @Test
    fun ignoresScriptAndStyleContentWhenClassifyingHtml() {
        val result = SignInClient.parseHtmlResult(
            html = """
                <style>.expired{content:"二维码已过期"}</style>
                <script>const msg="二维码已过期";</script>
                <div>签到课程：高等数学</div><div>签到成功</div>
            """.trimIndent(),
            httpCode = 200,
            elapsedMs = 150L
        )

        assertEquals(SignStatus.SUCCESS, result.status)
        assertEquals("签到成功", result.message)
        assertEquals("高等数学", result.courseName)
    }

    @Test
    fun trimsTrailingPunctuationOnGenericFailure() {
        val result = SignInClient.parseHtmlResult(
            html = "<div>签到失败：不在签到时间内，请稍后</div>",
            httpCode = 200,
            elapsedMs = 120L
        )

        assertEquals(SignStatus.FAILED, result.status)
        assertEquals("不在签到时间内", result.message)
    }

    @Test
    fun classifiesAlreadySignedAndNotEnrolled() {
        val already = SignInClient.parseHtmlResult("<div>已签到过</div>", 200, 100L)
        assertEquals(SignStatus.ALREADY_SIGNED, already.status)

        val notEnrolled = SignInClient.parseHtmlResult("<div>未加入此课程</div>", 200, 100L)
        assertEquals(SignStatus.NOT_ENROLLED, notEnrolled.status)
    }
}
