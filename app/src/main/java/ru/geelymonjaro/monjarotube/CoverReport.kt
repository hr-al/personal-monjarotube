package ru.geelymonjaro.monjarotube

import android.net.Uri
import org.json.JSONArray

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
        recent.addLast("$host · $category $code")
    }

    fun summary(): String = recent.groupingBy { it }.eachCount().entries.joinToString("\n") {
        "${it.key} × ${it.value}"
    }.ifBlank { "Ошибок запросов к известным серверам обложек не зарегистрировано." }
}

internal object CoverReport {
    fun format(raw: String?, errors: String): String {
        val rows = try { JSONArray(raw) } catch (_: Exception) {
            return "Снимок страницы недоступен. Откройте каталог YouTube и повторите проверку."
        }
        val labels = mapOf("loaded" to "Загружена", "pending" to "Загружается",
            "deferred" to "Ожидает изображения", "failed" to "Не загрузилась")
        val counts = mutableMapOf<String, Int>()
        val details = mutableListOf<String>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONArray(index) ?: continue
            val state = row.optString(0)
            val label = labels[state] ?: continue
            counts[state] = counts.getOrDefault(state, 0) + 1
            val host = row.optString(1).takeIf(imageHost::matches)
            details += "${details.size + 1}. $label" + (host?.let { " · $it" } ?: "")
        }
        return buildString {
            append("Обложек в видимой части страницы: ${details.size}\n")
            if (details.isEmpty()) {
                append("Откройте ленту или поиск и прокрутите до карточек с видео.")
            } else {
                append("Загружено: ${counts["loaded"] ?: 0} · Загружается: ${counts["pending"] ?: 0}\n")
                append("Ожидают изображения: ${counts["deferred"] ?: 0} · С ошибкой: ${counts["failed"] ?: 0}\n\n")
                append(details.joinToString("\n"))
            }
            append("\n\nПоследние ошибки запросов обложек на странице (до 32)\n$errors")
            append("\n\nОшибки сгруппированы по серверу и могут относиться к карточкам за пределами экрана.")
        }
    }
}
