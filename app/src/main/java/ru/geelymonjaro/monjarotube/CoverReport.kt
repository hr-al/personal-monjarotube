package ru.geelymonjaro.monjarotube

import android.net.Uri
import android.webkit.WebViewClient
import org.json.JSONObject

private val imageHost = Regex("""i[0-9]*\.ytimg\.com|img\.youtube\.com""")
private val imagePaths = listOf("/vi/", "/vi_webp/", "/vi_live/", "/an_webp/")

/** Only host, category and numeric code survive a WebView callback. */
internal class CoverErrors {
    private val recent = ArrayDeque<String>()

    fun clear() = recent.clear()

    fun record(uri: Uri, category: String, code: Int) {
        val host = uri.host ?: return
        if (uri.scheme != "https" || !imageHost.matches(host)) return
        val path = uri.encodedPath ?: return
        if (imagePaths.none { path.startsWith(it) }) return
        if (recent.size == 32) recent.removeFirst()
        val reason = if (category == "WebView") when (code) {
            WebViewClient.ERROR_TIMEOUT -> " · таймаут"
            WebViewClient.ERROR_UNKNOWN -> " · общая ошибка"
            else -> ""
        } else ""
        recent.addLast("$host · $category $code$reason")
    }

    fun summary(): String = recent.groupingBy { it }.eachCount().entries.joinToString("\n") {
        "${it.key} × ${it.value}"
    }.ifBlank { "Ошибок запросов к известным серверам обложек не зарегистрировано." }
}

internal object CoverReport {
    fun format(raw: String?, progress: Int, errors: String): String {
        val snapshot = try { JSONObject(raw.orEmpty()) } catch (_: Exception) { null }
        val rows = snapshot?.optJSONArray("covers")
        val readyState = when (snapshot?.optString("readyState")) {
            "loading" -> "документ загружается"
            "interactive" -> "документ готов, ресурсы ещё загружаются"
            "complete" -> "браузер завершил загрузку документа"
            else -> "состояние документа недоступно"
        }
        val labels = mapOf("loaded" to "Загружена", "pending" to "Загружается",
            "deferred" to "Ожидает загрузки", "failed" to "Ошибка загрузки", "empty" to "Карточка без видимой обложки")
        val counts = mutableMapOf<String, Int>()
        val details = mutableListOf<String>()
        for (index in 0 until (rows?.length() ?: 0)) {
            val row = rows?.optJSONArray(index) ?: continue
            val state = row.optString(0)
            val label = labels[state] ?: continue
            counts[state] = counts.getOrDefault(state, 0) + 1
            val host = row.optString(1).takeIf(imageHost::matches)
            details += "${details.size + 1}. $label" + (host?.let { " · $it" } ?: "")
        }
        return buildString {
            append("Загрузка страницы WebView: $progress % · $readyState\n\n")
            if (rows == null) {
                append("Снимок страницы недоступен. Откройте каталог YouTube и повторите проверку.")
            } else if (details.isEmpty()) {
                append("Диагностика не распознала карточки в текущей области страницы.")
            } else {
                append("Распознано карточек и обложек в видимой части страницы: ${details.size}\n")
                append("Загружено: ${counts["loaded"] ?: 0} · Загружается: ${counts["pending"] ?: 0}\n")
                append("Ожидают загрузки: ${counts["deferred"] ?: 0} · С ошибкой: ${counts["failed"] ?: 0}\n")
                append("Без видимой обложки: ${counts["empty"] ?: 0}\n\n")
                append(details.joinToString("\n"))
            }
            append("\n\nПоследние ошибки запросов обложек на странице (до 32)\n$errors")
            append("\n\nОшибки сгруппированы по серверу и могут относиться к карточкам за пределами экрана.")
        }
    }
}
