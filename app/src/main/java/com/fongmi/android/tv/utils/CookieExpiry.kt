package com.fongmi.android.tv.utils

internal object CookieExpiry {
    private val expired = Regex(
        """(?<![a-z0-9_])(?:cookie|ck)\s*(?:已?(?:失效|[过過]期)|expired\b)""",
        RegexOption.IGNORE_CASE
    )

    @JvmStatic
    fun matches(text: String?): Boolean = !text.isNullOrEmpty() && expired.containsMatchIn(text)

    @JvmStatic
    fun isQuark(text: String?): Boolean =
        text != null && matches(text) && ("夸克" in text || text.contains("quark", ignoreCase = true))
}
