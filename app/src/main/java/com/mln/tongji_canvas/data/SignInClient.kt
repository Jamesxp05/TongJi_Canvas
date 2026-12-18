package com.mln.tongji_canvas.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

enum class SignStatus { SUCCESS, ALREADY_SIGNED, NOT_ENROLLED, QR_EXPIRED, CREDENTIAL_EXPIRED, NETWORK_ERROR, FAILED }

data class SignResult(
    val status: SignStatus,
    val message: String,
    val httpCode: Int? = null,
    val elapsedMs: Long = 0,
    val courseName: String? = null,
    val html: String? = null
) {
    val signed: Boolean get() = status == SignStatus.SUCCESS || status == SignStatus.ALREADY_SIGNED
    val retryable: Boolean get() = status == SignStatus.FAILED || status == SignStatus.QR_EXPIRED || status == SignStatus.NETWORK_ERROR
}

object SignInClient {
    private const val MOBILE_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; SM-G998B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Mobile Safari/537.36"
    private const val ACCEPT_HTML =
        "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8"
    private const val ACCEPT_LANGUAGE = "zh-CN,zh;q=0.9,en;q=0.8"

    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .cache(null)
        .build()
    private val sessionCookie = Regex("(?:^|;)\\s*_canvas_middle_session=([^;\\s]+)")
    private val cookieHeaderPrefix = Regex("(?i)^cookie:\\s*")
    private val scriptBlock = Regex("(?is)<script\\b[^>]*>.*?</script>")
    private val styleBlock = Regex("(?is)<style\\b[^>]*>.*?</style>")
    private val htmlTag = Regex("<[^>]+>")
    private val whitespace = Regex("\\s+")
    private val coursePattern = Regex("签到课程\\s*[:：]\\s*([^\\s]+)")
    private val failure = Regex("签到失败\\s*[:：]\\s*([^\\s<,，。;；!！]+)")

    private val validScanPaths = setOf("/lms/mobile/forscan", "/lms/mobile/forscan/")

    // Classroom QR codes use this endpoint both with and without a trailing slash.
    internal fun parseTarget(url: String): HttpUrl? {
        val target = url.trim().toHttpUrlOrNull() ?: return null
        val hasValidCourseCode = target.queryParameterValues("courseCode").singleOrNull()?.isNotBlank() == true
        val hasValidRollCallToken = target.queryParameterValues("rollCallToken").singleOrNull()?.isNotBlank() == true
        return target.takeIf {
            it.scheme == "https" &&
                it.host == "canvas.tongji.edu.cn" &&
                it.port == 443 &&
                it.username.isEmpty() &&
                it.password.isEmpty() &&
                it.encodedPath in validScanPaths &&
                hasValidCourseCode &&
                hasValidRollCallToken
        }
    }

    fun validTarget(url: String): Boolean = parseTarget(url) != null

    internal fun buildRequest(target: HttpUrl, cookie: String): Request = Request.Builder()
        .url(target)
        .header("Cookie", "_canvas_middle_session=$cookie")
        .header("User-Agent", MOBILE_USER_AGENT)
        .header("Accept", ACCEPT_HTML)
        .header("Accept-Language", ACCEPT_LANGUAGE)
        .header("Cache-Control", "no-cache")
        .header("Pragma", "no-cache")
        .header("Upgrade-Insecure-Requests", "1")
        .get()
        .build()

    internal fun extractVisibleText(html: String): String = html
        .replace(scriptBlock, " ")
        .replace(styleBlock, " ")
        .replace(htmlTag, " ")
        .replace("&nbsp;", " ")
        .replace("&#160;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace(whitespace, " ")
        .trim()

    internal fun parseHtmlResult(html: String, httpCode: Int, elapsedMs: Long): SignResult {
        val text = extractVisibleText(html)
        val course = coursePattern.find(text)?.groupValues?.get(1)?.takeIf { it != "无" }
        val (status, message) = when {
            listOf("已签过", "已签到过", "已经签到", "重复签到").any(text::contains) ->
                SignStatus.ALREADY_SIGNED to "已签到过"
            listOf("二维码已过期", "二维码过期", "二维码已失效", "二维码失效").any(text::contains) ->
                SignStatus.QR_EXPIRED to "二维码已过期，请重新扫码"
            text.contains("签到超时") ->
                SignStatus.FAILED to "签到超时"
            text.contains("未加入此课程") ->
                SignStatus.NOT_ENROLLED to "未加入此课程"
            text.contains("未知错误") ->
                SignStatus.FAILED to "未知错误"
            text.contains("签到失败") ->
                SignStatus.FAILED to (failure.find(text)?.groupValues?.get(1)?.ifBlank { null } ?: "签到失败")
            text.contains("签到成功") ->
                SignStatus.SUCCESS to "签到成功"
            else ->
                SignStatus.FAILED to "未识别的签到结果"
        }
        return SignResult(status, message, httpCode, elapsedMs, course, html)
    }

    suspend fun sign(session: UserSession, url: String): SignResult = withContext(Dispatchers.IO) {
        val started = System.nanoTime()
        fun result(status: SignStatus, message: String, code: Int? = null, course: String? = null) =
            SignResult(status, message, code, (System.nanoTime() - started) / 1_000_000, course)
        val target = parseTarget(url) ?: return@withContext result(SignStatus.FAILED, "签到二维码无效")
        val raw = session.accessToken?.trim()?.replace(cookieHeaderPrefix, "")?.trim().orEmpty()
        val cookie = sessionCookie.find(raw)?.groupValues?.get(1)
            ?: raw.takeIf { it.isNotBlank() && '=' !in it && ';' !in it }
            ?: return@withContext result(SignStatus.CREDENTIAL_EXPIRED, "账号缺少 Canvas 登录凭据")
        val request = buildRequest(target, cookie)
        try {
            client.newCall(request).execute().use { response ->
                if (response.code in 300..399 || response.code == 401 || response.code == 403) {
                    return@withContext result(SignStatus.CREDENTIAL_EXPIRED, "登录已失效，请重新导入账号", response.code)
                }
                if (!response.isSuccessful) {
                    return@withContext result(SignStatus.FAILED, "HTTP ${response.code}", response.code)
                }
                val html = response.body?.string().orEmpty()
                parseHtmlResult(html, response.code, (System.nanoTime() - started) / 1_000_000)
            }
        } catch (e: IOException) {
            result(SignStatus.NETWORK_ERROR, "网络请求失败，请重新扫码重试")
        }
    }
}
