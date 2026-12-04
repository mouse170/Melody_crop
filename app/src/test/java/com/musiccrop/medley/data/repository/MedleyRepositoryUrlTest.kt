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
}
