package ru.geelymonjaro.monjarotube

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GitHubUpdatesTest {
    private fun fixture(name: String = "1.0.1"): JSONObject {
        val version = requireNotNull(UpdatePolicy.version(name, allowBeta = true))
        return JSONObject().put("draft", false).put("prerelease", version.beta != null)
            .put("tag_name", "v$version").put("html_url", UpdatePolicy.releaseUrl(version))
            .put("body", "Release notes").put("assets", JSONArray().put(JSONObject()
                .put("name", UpdatePolicy.apkName(version)).put("state", "uploaded").put("size", 12345)
                .put("browser_download_url", UpdatePolicy.downloadUrl(version))))
    }

    private fun rejected(root: JSONObject) {
        assertTrue(runCatching { GitHubUpdates.parse(root.toString()) }.isFailure)
    }

    @Test fun acceptsPublishedStableReleaseWithExpectedApk() {
        val release = GitHubUpdates.parse(fixture().toString())
        assertEquals("1.0.1", release.version.toString())
        assertEquals("Release notes", release.notes)
    }

    @Test fun optInSelectsNewestEligibleReleaseInAnyOrder() {
        val beta = fixture("1.0.2-beta.10")
        val candidates = JSONArray()
            .put(fixture("1.0.2-beta.2"))
            .put(fixture("1.0.1"))
            .put(fixture("9.0.0-beta.1").put("draft", true))
            .put(fixture("8.0.0-beta.1").put("assets", JSONArray()))
            .put(fixture("7.0.0-beta.1").put("prerelease", false))
            .put(fixture("6.0.0").put("prerelease", true))
            .put(fixture("5.0.0-beta.1").apply {
                getJSONArray("assets").getJSONObject(0).put("browser_download_url", "https://evil.test/update.apk")
            })
            .put(beta)
        rejected(beta)
        assertEquals("1.0.2-beta.10", GitHubUpdates.bestInPage(candidates.toString())?.version.toString())
        candidates.put(fixture("1.0.2"))
        assertEquals("1.0.2", GitHubUpdates.bestInPage(candidates.toString())?.version.toString())
    }

    @Test fun rejectsDraftPreviewMissingApkOrUntrustedLinks() {
        rejected(fixture().put("draft", true))
        rejected(fixture().put("prerelease", true))
        rejected(fixture().put("assets", JSONArray()))
        rejected(fixture().put("html_url", "https://evil.test/release"))
        val root = fixture()
        root.getJSONArray("assets").getJSONObject(0).put("browser_download_url", "https://evil.test/update.apk")
        rejected(root)
        val oversized = fixture()
        oversized.getJSONArray("assets").getJSONObject(0).put("size", 104857601)
        rejected(oversized)
    }
}
