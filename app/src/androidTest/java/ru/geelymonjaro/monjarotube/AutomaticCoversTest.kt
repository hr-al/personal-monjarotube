package ru.geelymonjaro.monjarotube

import android.content.Intent
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.*
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AutomaticCoversTest {
    @Test fun recoversStalledImageAndEmptySlotWhileOriginalRequestIsOpen() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val script = context.assets.open("automatic-covers.js").bufferedReader().use { it.readText() }
        val pending = PipedInputStream()
        val writer = PipedOutputStream(pending)
        val requests = CopyOnWriteArrayList<String>()
        val png = ByteArrayOutputStream().use {
            Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
            it.toByteArray()
        }
        lateinit var view: WebView
        fun snapshot(js: String): JSONObject {
            val done = CountDownLatch(1)
            var raw = ""
            instrumentation.runOnMainSync { view.evaluateJavascript(js) { raw = it; done.countDown() } }
            assertTrue(done.await(4, TimeUnit.SECONDS))
            return JSONObject(raw)
        }
        try {
            instrumentation.runOnMainSync {
                view = WebView(activity)
                activity.addContentView(view, ViewGroup.LayoutParams(-1, -1))
                view.settings.javaScriptEnabled = true
                view.webViewClient = object : WebViewClient() {
                    override fun onPageCommitVisible(v: WebView, url: String?) { v.evaluateJavascript(script, null) }
                    override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse {
                        requests.add(r.url.toString())
                        if (r.url.path == "/vi/stalled0001/slow.jpg") return WebResourceResponse("image/png", null, pending)
                        if (r.url.host == "i3.ytimg.com" && r.url.path!!.contains("missing0002"))
                            return WebResourceResponse("text/plain", null, 503, "Unavailable", emptyMap(), byteArrayOf().inputStream())
                        return WebResourceResponse("image/png", null, png.inputStream())
                    }
                }
                val html = """<meta name="viewport" content="width=device-width">
                    <style>img,ytm-thumbnail-cover{display:block;width:96px;height:50px}</style>
                    <img id="stalled" src="https://i.ytimg.com/vi/stalled0001/slow.jpg?private=yes">
                    <img id="healthy" src="https://i.ytimg.com/vi/healthy0003/ok.jpg">
                    <a id="link" href="/watch?v=missing0002"><ytm-thumbnail-cover></ytm-thumbnail-cover></a>
                    <video id="player"></video><script>window.originalPlayer=document.querySelector('video')</script>
                    <a style="position:absolute;top:5000px" href="/watch?v=outside0004"><ytm-thumbnail-cover></ytm-thumbnail-cover></a>"""
                view.loadDataWithBaseURL("https://m.youtube.com/", html, "text/html", "UTF-8", null)
            }
            val state = """({stalled:document.querySelector('#stalled')?.currentSrc,
                width:document.querySelector('#stalled')?.naturalWidth,
                empty:document.querySelector('#link img')?.currentSrc,
                healthy:document.querySelector('#healthy')?.currentSrc,
                samePlayer:window.originalPlayer===document.querySelector('video')})"""
            val until = android.os.SystemClock.elapsedRealtime() + 18_000
            var result = snapshot(state)
            while (result.optString("empty").isEmpty() || result.optInt("width") == 0) {
                if (android.os.SystemClock.elapsedRealtime() >= until) break
                Thread.sleep(150)
                result = snapshot(state)
            }
            assertEquals("$result $requests", "https://i3.ytimg.com/vi/stalled0001/hqdefault.jpg", result.optString("stalled"))
            assertEquals(10, result.optInt("width"))
            assertEquals("https://i1.ytimg.com/vi/missing0002/hqdefault.jpg", result.optString("empty"))
            assertEquals("https://i.ytimg.com/vi/healthy0003/ok.jpg", result.optString("healthy"))
            assertTrue(result.getBoolean("samePlayer"))
            assertFalse(requests.any { it.contains("outside0004") })
            assertFalse(requests.any { !it.contains("i.ytimg.com") && it.contains("private") })
        } finally {
            writer.close()
            instrumentation.runOnMainSync {
                (view.parent as? ViewGroup)?.removeView(view)
                view.destroy()
                activity.finish()
            }
        }
    }
}
