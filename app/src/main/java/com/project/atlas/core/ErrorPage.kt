package com.project.atlas.core

import android.content.Context

object ErrorPage {
    const val ACTION_SCHEME = "atlas-action://"
    const val ACTION_RETRY = ACTION_SCHEME + "retry"
    const val ACTION_BACK = ACTION_SCHEME + "back"

    private val PLACEHOLDER = Regex("\\{\\{([A-Z_]+)\\}\\}")

    fun render(
        ctx: Context,
        title: String,
        body: String,
        failedUrl: String,
        retryLabel: String,
        backLabel: String,
    ): String {
        val template = runCatching {
            ctx.assets.open("error_page.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrElse { return "<p>" + escape(body) + "</p>" }
        val values = mapOf(
            "TITLE" to escape(title),
            "BODY" to escape(body),
            "URL" to escape(failedUrl),
            "RETRY" to escape(retryLabel),
            "BACK" to escape(backLabel),
            "RETRY_HREF" to ACTION_RETRY,
            "BACK_HREF" to ACTION_BACK,
        )
        return PLACEHOLDER.replace(template) { m -> values[m.groupValues[1]] ?: m.value }
    }

    private fun escape(s: String): String = buildString(s.length) {
        for (c in s) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(c)
            }
        }
    }
}
