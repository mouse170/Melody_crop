package com.musiccrop.medley.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioDownloadManagerCookieTest {

    @Test
    fun `formats WebView cookie headers into valid Netscape cookies_txt format`() {
        val rawMap = linkedMapOf(
            ".instagram.com" to "csrftoken=abc123; sessionid=99999%3Axyz; ds_user_id=12345",
            ".youtube.com" to "SAPISID=foo=bar; PREF=tz=Asia.Taipei"
        )

        val (text, count) = AudioDownloadManager.buildNetscapeCookieText(rawMap)
        assertEquals(5, count)

        val dataLines = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(5, dataLines.size)
        assertTrue(dataLines[0].startsWith(".instagram.com\tTRUE\t/\tTRUE\t"))
        assertTrue(dataLines.any { it.contains("\tSAPISID\tfoo=bar") })
    }
}
