package com.stocksim.app.data.remote

import java.nio.charset.Charset

/**
 * Tencent's quote endpoint answers `text/html; charset=GBK`. Decoding it as
 * UTF-8 produces mojibake stock names (e.g. "璐靛窞鑼呭彴" instead of
 * "贵州茅台"), which is the easiest mistake to make in this layer.
 *
 * [decode] prefers GBK and only falls back to UTF-8 when GBK leaves U+FFFD
 * replacement characters, so both GBK answers (qt.gtimg.cn) and UTF-8 answers
 * (web.ifzq.gtimg.cn JSON, smartbox hints after \uXXXX unescaping) are safe.
 * A wrong decode is worse than no data, so the caller never re-interprets a
 * name: invalid prices fail upstream instead.
 */
object GbkBody {

    /** The GBK charset; Android and the JVM both ship it. */
    val charset: Charset = runCatching { Charset.forName("GBK") }.getOrDefault(Charsets.UTF_8)

    private const val REPLACEMENT = '\uFFFD'

    fun decode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        if (charset == Charsets.UTF_8) return String(bytes, Charsets.UTF_8)
        val gbkText = String(bytes, charset)
        return if (gbkText.contains(REPLACEMENT)) {
            String(bytes, Charsets.UTF_8)
        } else {
            gbkText
        }
    }

    /** True when [text] still contains undecodable bytes (used for diagnostics). */
    fun looksMojibake(text: String): Boolean = text.contains(REPLACEMENT)
}
