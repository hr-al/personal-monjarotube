package ru.geelymonjaro.monjarotube

import android.graphics.Bitmap
import android.net.Uri
import android.webkit.*
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class CoverDiagnosticsTest {
    @Test fun snapshotCountsCardsWithAndWithoutImagesWithoutReloading() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val script = context.assets.open("cover-diagnostics.js").bufferedReader().use { it.readText() }
        val pageReady = CountDownLatch(1)
        val finished = CountDownLatch(1)
        lateinit var view: WebView
        var rows = ""
        val requested = java.util.concurrent.atomic.AtomicInteger()
        val png = ByteArrayOutputStream().use { out ->
            Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
        instrumentation.runOnMainSync {
            view = WebView(context)
            view.layout(0, 0, 900, 500)
            view.settings.javaScriptEnabled = true
            view.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse {
                    requested.incrementAndGet()
                    val ok = r.url.path == "/vi/example/ok.jpg"
                    return WebResourceResponse("image/png", null, if (ok) 200 else 404, if (ok) "OK" else "Missing",
                        emptyMap(), (if (ok) png else byteArrayOf()).inputStream())
                }
                override fun onPageFinished(v: WebView, url: String?) { pageReady.countDown() }
            }
            val html = """<meta name="viewport" content="width=device-width"><link rel="icon" href="data:,"><style>
                    img { display:block; width:80px; height:44px }
                    .slot, .thumbnail-link { display:block; width:120px; height:65px; background:#444 }
                    ytm-video-with-context-renderer { display:block }
                </style>
                <img src="https://i.ytimg.com/vi/example/ok.jpg?private=value">
                <img src="https://i.ytimg.com/vi/example/missing.jpg">
                <ytm-thumbnail-cover><img data-src="https://i.ytimg.com/vi/example/lazy.jpg"></ytm-thumbnail-cover>
                <ytm-video-with-context-renderer>
                    <a href="/watch?v=one"><yt-thumbnail-view-model class="slot"><div class="ytThumbnailViewModelImage"></div></yt-thumbnail-view-model></a>
                    <a href="/watch?v=one">Title of the same card</a>
                </ytm-video-with-context-renderer>
                <ytm-video-with-context-renderer><span>Card with no image slot or link</span></ytm-video-with-context-renderer>
                <a class="thumbnail-link" href="/watch?v=three"></a>
                <yt-thumbnail-view-model class="slot"><a class="thumbnail-link" href="/watch?v=four"></a></yt-thumbnail-view-model>
                <a href="/watch?v=text">Standalone text link</a>
                <img src="https://other.test/avatar.jpg">
                <img style="position:absolute;top:5000px" src="https://i.ytimg.com/vi/example/offscreen.jpg">"""
            view.loadDataWithBaseURL("https://m.youtube.com/", html, "text/html", "UTF-8", null)
        }
        try {
            assertTrue(pageReady.await(15, TimeUnit.SECONDS))
            val before = requested.get()
            instrumentation.runOnMainSync { view.evaluateJavascript(script) { rows = it; finished.countDown() } }
            assertTrue(finished.await(10, TimeUnit.SECONDS))
            val snapshot = JSONObject(rows)
            assertEquals("complete", snapshot.getString("readyState"))
            val covers = snapshot.getJSONArray("covers")
            assertEquals(rows, 7, covers.length())
            assertEquals(listOf("loaded", "failed", "deferred", "empty", "empty", "empty", "empty"),
                (0 until covers.length()).map { covers.getJSONArray(it).getString(0) })
            assertEquals(before, requested.get())
            val errors = CoverErrors()
            errors.record(Uri.parse("https://i.ytimg.com/vi/private-id/missing?token=private"), "HTTP", 404)
            errors.record(Uri.parse("https://accounts.google.com/private"), "HTTP", 403)
            errors.record(Uri.parse("https://i.ytimg.com/vi/private-id/timeout.jpg"), "WebView", WebViewClient.ERROR_TIMEOUT)
            val report = CoverReport.format(rows, 86, errors.summary())
            assertTrue(report.contains("86 %"))
            assertTrue(report.contains("Без видимой обложки: 4"))
            assertTrue(report.contains("WebView -8 · таймаут"))
            assertFalse(report.contains("Title of the same card"))
            assertTrue(CoverReport.format(null, 86, errors.summary()).contains("WebView -8 · таймаут"))
            assertTrue(report.contains("i.ytimg.com · HTTP 404"))
            assertFalse(report.contains("private"))
            assertFalse(report.contains("accounts.google"))
            assertFalse(report.contains("/vi/"))
        } finally { instrumentation.runOnMainSync { view.destroy() } }
    }
}
