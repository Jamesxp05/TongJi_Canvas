package com.mln.tongji_canvas.data

import org.junit.Assert.assertFalse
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
}
