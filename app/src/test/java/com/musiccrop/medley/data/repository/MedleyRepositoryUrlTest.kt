package com.musiccrop.medley.data.repository

import org.junit.Assert.assertEquals
import org.junit.Test

class MedleyRepositoryUrlTest {

    @Test
    fun `extracts and normalizes YouTube Music share URL stripping radio playlist params`() {
        val sharedText = "The Boys https://music.youtube.com/watch?v=6pA_Tou-DPI&list=RDAMVM6pA_Tou-DPI&feature=share"
        val extracted = MedleyRepository.extractFirstUrl(sharedText)!!
        val normalized = MedleyRepository.normalizeSourceUrl(extracted)

        assertEquals("https://music.youtube.com/watch?v=6pA_Tou-DPI", normalized)
        assertEquals("YT_MUSIC", MedleyRepository.detectPlatform(normalized))
    }

    @Test
    fun `distinguishes YouTube, YouTube Music, and Instagram platforms`() {
        assertEquals("YOUTUBE", MedleyRepository.detectPlatform("https://youtu.be/6pA_Tou-DPI"))
        assertEquals("YT_MUSIC", MedleyRepository.detectPlatform("https://music.youtube.com/watch?v=6pA_Tou-DPI"))
        assertEquals("INSTAGRAM", MedleyRepository.detectPlatform("https://www.instagram.com/reel/ABC123/"))
    }

    @Test
    fun `normalizes YouTube and Instagram URLs stripping tracking params to match duplicates`() {
        val ytShare = MedleyRepository.normalizeSourceUrl("https://youtu.be/6pA_Tou-DPI?si=abc123XYZ")
        val ytWeb = MedleyRepository.normalizeSourceUrl("https://www.youtube.com/watch?v=6pA_Tou-DPI&t=12s&feature=share")
        val ytShorts = MedleyRepository.normalizeSourceUrl("https://www.youtube.com/shorts/6pA_Tou-DPI?feature=share")
        assertEquals("https://www.youtube.com/watch?v=6pA_Tou-DPI", ytShare)
        assertEquals(ytShare, ytWeb)
        assertEquals(ytShare, ytShorts)

        val ig1 = MedleyRepository.normalizeSourceUrl("https://www.instagram.com/reel/C8xyz123/?igsh=MzRlODBiNWFlZA==")
        val ig2 = MedleyRepository.normalizeSourceUrl("https://www.instagram.com/reel/C8xyz123?utm_source=ig_web_copy_link")
        assertEquals("https://www.instagram.com/reel/C8xyz123/", ig1)
        assertEquals(ig1, ig2)
    }
}
