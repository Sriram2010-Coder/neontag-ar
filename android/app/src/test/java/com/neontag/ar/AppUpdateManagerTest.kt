package com.neontag.ar

import com.neontag.ar.updater.AppUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {

    @Test
    fun `semantic version comparison detects newer versions cleanly`() {
        assertTrue(AppUpdateManager.isNewerVersion("v1.0.1", "1.0.0"))
        assertTrue(AppUpdateManager.isNewerVersion("v1.2", "1.1.9"))
        assertTrue(AppUpdateManager.isNewerVersion("2.0.0-beta1", "1.9.9"))
        assertFalse(AppUpdateManager.isNewerVersion("v1.0.0", "1.0.0"))
        assertFalse(AppUpdateManager.isNewerVersion("v0.9.9", "1.0.0"))
    }

    @Test
    fun `normalize repo slug handles full github urls and owner repo syntax`() {
        assertEquals("sri/neontag-ar", AppUpdateManager.normalizeRepoSlug("sri/neontag-ar"))
        assertEquals("sri/neontag-ar", AppUpdateManager.normalizeRepoSlug("https://github.com/sri/neontag-ar/"))
        assertEquals("sri/neontag-ar", AppUpdateManager.normalizeRepoSlug("https://github.com/sri/neontag-ar.git"))
    }

    @Test
    fun `parse release json picks apk asset and ignores non apk files`() {
        val sampleJson = """
            {
              "tag_name": "v1.2.0",
              "name": "NeonTag AR 1.2.0",
              "body": "Added first-person gloved hands and auto-fire!",
              "assets": [
                {
                  "name": "notes.txt",
                  "browser_download_url": "https://github.com/sri/neontag-ar/releases/download/v1.2.0/notes.txt",
                  "size": 1024
                },
                {
                  "name": "neontag-ar-v1.2.0.apk",
                  "browser_download_url": "https://github.com/sri/neontag-ar/releases/download/v1.2.0/neontag-ar-v1.2.0.apk",
                  "size": 55678900
                }
              ]
            }
        """.trimIndent()

        val release = AppUpdateManager.parseReleaseJson(sampleJson)
        assertNotNull(release)
        assertEquals("v1.2.0", release!!.tagName)
        assertEquals("neontag-ar-v1.2.0.apk", release.apkFileName)
        assertEquals(55678900L, release.apkSizeBytes)
        assertTrue(release.changelog.contains("gloved hands"))

        val noApkJson = """{"tag_name":"v1.2.0","assets":[{"name":"src.zip","browser_download_url":"https://x/y.zip"}]}"""
        assertNull(AppUpdateManager.parseReleaseJson(noApkJson))
    }

    @Test
    fun `update dialog width computation never throws on small or large screens`() {
        for (w in listOf(480, 720, 1080, 1920, 2760)) {
            val dialogW = com.neontag.ar.updater.UpdateDialogHelper.computeDialogWidthPx(w)
            assertTrue(dialogW in 320..w)
        }
    }
}
