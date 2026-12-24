package com.vmapps.stream

import com.vmapps.stream.data.UrlHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlHelperTest {

    @Test
    fun extractFirstUrl_stripsTrailingPunctuation() {
        val text = "Watch this https://youtu.be/abc123XYZ! Amazing."
        assertEquals("https://youtu.be/abc123XYZ", UrlHelper.extractFirstUrl(text))
    }

    @Test
    fun extractFirstUrl_returnsNullForPlainText() {
        assertNull(UrlHelper.extractFirstUrl("no links here"))
        assertNull(UrlHelper.extractFirstUrl(null))
        assertNull(UrlHelper.extractFirstUrl("   "))
    }

    @Test
    fun isSupportedMediaUrl_acceptsVideoPlatformsAndDirectMedia() {
        assertTrue(UrlHelper.isSupportedMediaUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertTrue(UrlHelper.isSupportedMediaUrl("https://youtube.com/shorts/abc123"))
        assertTrue(UrlHelper.isSupportedMediaUrl("https://youtu.be/abc123"))
        assertTrue(UrlHelper.isSupportedMediaUrl("https://www.instagram.com/reel/xyz/"))
        assertTrue(UrlHelper.isSupportedMediaUrl("https://soundcloud.com/artist/track"))
        assertTrue(UrlHelper.isSupportedMediaUrl("https://example.com/stream/video.mp4"))
        assertTrue(UrlHelper.isSupportedMediaUrl("https://example.com/audio/song.m4a"))
    }

    @Test
    fun isSupportedMediaUrl_blocksNonMediaAndGitHubLinks() {
        assertFalse(UrlHelper.isSupportedMediaUrl("https://raw.githubusercontent.com/VM-Apps-Studio/vm-app-releases/main/versions.json"))
        assertFalse(UrlHelper.isSupportedMediaUrl("https://github.com/VM-Apps-Studio/vm-stream"))
        assertFalse(UrlHelper.isSupportedMediaUrl("https://example.com/app-release.apk"))
        assertFalse(UrlHelper.isSupportedMediaUrl("https://example.com/archive.zip"))
        assertFalse(UrlHelper.isSupportedMediaUrl("not a url"))
    }

    @Test
    fun formatters_produceExpectedDisplayStrings() {
        assertEquals("1:05", UrlHelper.formatDuration(65L))
        assertEquals("1:01:05", UrlHelper.formatDuration(3665L))
        assertEquals("", UrlHelper.formatDuration(0L))

        assertEquals("2026-12-22", UrlHelper.formatUploadDate("2026-12-22T10:15:00Z"))
        assertEquals("", UrlHelper.formatUploadDate("   "))

        assertEquals("1.2M", UrlHelper.formatViews(1_200_000L))
        assertEquals("79.3K", UrlHelper.formatViews(79_300L))
        assertEquals("713K", UrlHelper.formatViews(713_000L))
        assertEquals("", UrlHelper.formatViews(-1L))

        assertEquals("1.5 MB", UrlHelper.formatBytes(1_572_864L))
        assertEquals("512 B", UrlHelper.formatBytes(512L))
    }
}
