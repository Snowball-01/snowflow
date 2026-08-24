package com.snowflow.shared.util

import kotlin.test.Test
import kotlin.test.assertIs

class UrlValidatorTest {
    @Test
    fun acceptsHttpAdaptiveAndCompatibilityStreams() {
        assertIs<UrlValidationResult.Valid>(UrlValidator.validate("http://example.com/video.mp4"))
        assertIs<UrlValidationResult.Valid>(UrlValidator.validate("https://example.com/master.m3u8"))
        assertIs<UrlValidationResult.Valid>(UrlValidator.validate("rtsp://example.com/live"))
        assertIs<UrlValidationResult.Valid>(UrlValidator.validate("rtmp://example.com/live/channel"))
        assertIs<UrlValidationResult.Valid>(UrlValidator.validate("smb://192.168.1.2/Movies/video.mkv"))
        assertIs<UrlValidationResult.Valid>(UrlValidator.validate("ftp://example.com/video.mkv"))
    }

    @Test
    fun rejectsMalformedAndUnsupportedSchemes() {
        assertIs<UrlValidationResult.Invalid>(UrlValidator.validate("not a url"))
        assertIs<UrlValidationResult.Invalid>(UrlValidator.validate("file:///private/video.mp4"))
        assertIs<UrlValidationResult.Invalid>(UrlValidator.validate("javascript://example.com/code"))
        assertIs<UrlValidationResult.Invalid>(UrlValidator.validate("https://"))
    }
}
