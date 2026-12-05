package ru.geelymonjaro.monjarotube

import org.junit.Assert.*
import org.junit.Test

class UpdatePolicyTest {
    @Test fun versionsCompareNumericallyAndOnlyStableTagsAreAccepted() {
        assertTrue(UpdatePolicy.version("v1.10.0")!! > UpdatePolicy.version("1.9.9")!!)
        assertEquals(UpdatePolicy.version("1.0.0"), UpdatePolicy.version("v1.0.0"))
        listOf("1.0", "1.0.0-beta", "1.0.0+local", "01.0.0", "1.0.0/other", "999999999.0.0", " 1.0.0").forEach {
            assertNull(it, UpdatePolicy.version(it))
        }
    }

    @Test fun betaNumbersSortNumericallyAndStableWinsForTheSameBaseVersion() {
        val beta2 = UpdatePolicy.version("v1.0.1-beta.2", allowBeta = true)!!
        val beta10 = UpdatePolicy.version("1.0.1-beta.10", allowBeta = true)!!
        assertEquals("1.0.1-beta.2", beta2.toString())
        assertTrue(UpdatePolicy.version("1.0.0")!! < beta2)
        assertTrue(beta2 < beta10)
        assertTrue(beta10 < UpdatePolicy.version("1.0.1")!!)
        assertTrue(UpdatePolicy.version("1.0.1")!! < UpdatePolicy.version("1.0.2-beta.1", allowBeta = true)!!)
        assertNull(UpdatePolicy.version("1.0.1-beta.02", allowBeta = true))
        assertNull(UpdatePolicy.version("1.0.1-beta.0", allowBeta = true))
    }

    @Test fun downloadCannotEscapeTheRepositoryReleaseOrUseAnUnexpectedScheme() {
        val version = UpdatePolicy.version("1.0.1")!!
        val valid = UpdatePolicy.downloadUrl(version)
        assertTrue(UpdatePolicy.trustedDownload(valid, version))
        listOf(valid.replace("https:", "http:"), valid.replace("github.com/", "github.com.evil.test/"),
            valid.replace("github.com/", "github.com@evil.test/"), valid.replace("personal-monjarotube", "other-project"),
            valid.replace("v1.0.1/", "v1.0.0/"), "$valid?redirect=elsewhere", "$valid#fragment",
            valid.replace("github.com/", "github.com:443/"), "file:///tmp/update.apk").forEach {
            assertFalse(it, UpdatePolicy.trustedDownload(it, version))
        }
    }
}
