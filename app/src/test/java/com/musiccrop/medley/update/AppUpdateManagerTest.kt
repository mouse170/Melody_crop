package com.musiccrop.medley.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {

    @Test
    fun `compares 4-part semantic versions accurately`() {
        assertTrue(AppUpdateManager.isNewerVersion("v0.1.0.12", "0.1.0.11"))
        assertTrue(AppUpdateManager.isNewerVersion("0.2.0.0", "0.1.0.11"))
        assertTrue(AppUpdateManager.isNewerVersion("0.1.0.1", "0.1.0"))
        assertFalse(AppUpdateManager.isNewerVersion("0.1.0.11", "0.1.0.11"))
        assertFalse(AppUpdateManager.isNewerVersion("0.1.0.9", "0.1.0.11"))
    }

    @Test
    fun `parses GitHub latest release JSON and extracts APK asset URL`() {
        val sampleJson = """
            {
              "tag_name": "v0.1.0.12",
              "body": "新增 App 內自動更新功能",
              "assets": [
                {
                  "name": "Medley_v0.1.0.12.apk",
                  "size": 165680000,
                  "browser_download_url": "https://github.com/mouse170/Melody_crop/releases/download/v0.1.0.12/Medley_v0.1.0.12.apk"
                }
              ]
            }
        """.trimIndent()

        val info = AppUpdateManager.parseReleaseJson(sampleJson)
        assertNotNull(info)
        assertEquals("0.1.0.12", info!!.versionName)
        assertEquals(165680000L, info.apkSizeBytes)
        assertTrue(info.apkDownloadUrl.endsWith(".apk"))
    }
}
