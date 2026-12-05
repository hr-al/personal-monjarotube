package ru.geelymonjaro.monjarotube

import android.graphics.Bitmap
import android.net.Uri
import android.webkit.*
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class CoverDiagnosticsTest {
    @Test fun snapshotInWebViewDistinguishesMissingAndDeferredWithoutReloading() {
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
            val html = """<meta name="viewport" content="width=device-width"><link rel="icon" href="data:,"><style>img{width:80px;height:44px}</style>
                <img src="https://i.ytimg.com/vi/example/ok.jpg?private=value">
                <img src="https://i.ytimg.com/vi/example/missing.jpg">
                <ytm-thumbnail-cover><img data-src="https://i.ytimg.com/vi/example/lazy.jpg"></ytm-thumbnail-cover>
                <img src="https://other.test/avatar.jpg">
                <img style="position:absolute;top:5000px" src="https://i.ytimg.com/vi/example/offscreen.jpg">"""
            view.loadDataWithBaseURL("https://m.youtube.com/", html, "text/html", "UTF-8", null)
        }
        try {
            assertTrue(pageReady.await(15, TimeUnit.SECONDS))
            val before = requested.get()
            instrumentation.runOnMainSync { view.evaluateJavascript(script) { rows = it; finished.countDown() } }
            assertTrue(finished.await(10, TimeUnit.SECONDS))
            val result = JSONArray(rows)
            assertEquals(rows, 3, result.length())
            assertEquals(listOf("loaded", "failed", "deferred"), (0..2).map { result.getJSONArray(it).getString(0) })
            assertEquals(before, requested.get())
            val errors = CoverErrors()
            errors.record(Uri.parse("https://i.ytimg.com/vi/private-id/missing?token=private"), "HTTP", 404)
            errors.record(Uri.parse("https://accounts.google.com/private"), "HTTP", 403)
            val report = CoverReport.format(rows, errors.summary())
            assertTrue(report.contains("i.ytimg.com · HTTP 404"))
            assertFalse(report.contains("private"))
            assertFalse(report.contains("accounts.google"))
            assertFalse(report.contains("/vi/"))
        } finally { instrumentation.runOnMainSync { view.destroy() } }
    }
}
