package com.raouf.grabit.engine

import com.raouf.grabit.engine.model.ErrorKind
import com.raouf.grabit.engine.model.RetryDecision
import com.raouf.grabit.engine.model.WaitReason
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.net.UnknownHostException

class ErrorClassifierTest {

    private fun check(kind: ErrorKind, vararg messages: String) =
        messages.forEach { assertEquals(it, kind, ErrorClassifier.classify(it)) }

    @Test
    fun network() = check(
        ErrorKind.NETWORK,
        "Unable to download webpage: <urlopen error [Errno 7] No address associated with hostname>",
        "Read timed out", "Connection reset by peer", "Network is unreachable",
    )

    @Test
    fun expired() = check(
        ErrorKind.EXPIRED,
        "HTTP Error 403: Forbidden",
        "ERROR: unable to download video data: HTTP Error 403: Forbidden",
    )

    @Test
    fun botCheckWinsOverCookies() = check(
        ErrorKind.BOT_CHECK,
        "Sign in to confirm you’re not a bot",
        "Sign in to confirm you're not a bot",
        "Sign in to confirm you’re not a bot. Use --cookies-from-browser or --cookies for the authentication",
    )

    @Test
    fun loginRequired() = check(
        ErrorKind.LOGIN_REQUIRED,
        "This video is private", "Sign in to confirm your age", "login required", "Use --cookies",
    )

    @Test
    fun geo() = check(ErrorKind.GEO, "This video is not available in your country", "geo restricted")

    @Test
    fun missingContentIsNotAPassingProblem() {
        check(
            ErrorKind.NOT_FOUND, "ERROR: [youtube:tab] PL1: YouTube said: The playlist does not exist.",
            "ERROR: [youtube] a: Video unavailable", "ERROR: [vimeo] 1: Unable to download webpage: HTTP Error 404: Not Found",
        )
        check(ErrorKind.EXPIRED, "ERROR: [youtube] a: Video unavailable. This content isn't available, try again later. The current session has been rate-limited by YouTube")
        check(ErrorKind.GEO, "ERROR: [youtube] a: Video unavailable. The uploader has not made this video available in your country")
        check(ErrorKind.LOGIN_REQUIRED, "ERROR: [youtube] a: Private video. Sign in if you've been granted access to this video")
    }

    @Test
    fun unsupported() = check(ErrorKind.UNSUPPORTED, "Unsupported URL: https://x.y", "No suitable extractor")

    @Test
    fun formatUnavailable() = check(ErrorKind.FORMAT_UNAVAILABLE, "Requested format is not available")

    @Test
    fun storage() = check(ErrorKind.STORAGE, "No space left on device", "unable to write data: [Errno 28]")

    @Test
    fun engine() = check(
        ErrorKind.ENGINE,
        "yt-dlp failed to initialize", "ffmpeg not found",
        "Traceback (most recent call last): File python3.11 ImportError: x",
    )

    @Test
    fun unknownMessageIsUnknownKind() {
        assertEquals(ErrorKind.UNKNOWN, ErrorClassifier.classify("something weird"))
        assertEquals(ErrorKind.UNKNOWN, ErrorClassifier.classify(null))
    }

    @Test
    fun causeIsUsed() {
        assertEquals(ErrorKind.NETWORK, ErrorClassifier.classify(null, UnknownHostException("h")))
        assertEquals(ErrorKind.STORAGE, ErrorClassifier.classify(null, IOException("write failed: ENOSPC")))
    }

    @Test
    fun policy() {
        fun after(ms: Long) = RetryDecision.RetryAfter(ms)
        val fail = RetryDecision.Fail
        val update = RetryDecision.RetryAfterEngineUpdate

        listOf(1, 9).forEach {
            assertEquals(RetryDecision.WaitFor(WaitReason.NETWORK), ErrorPolicy.decide(ErrorKind.NETWORK, it))
            assertEquals(RetryDecision.WaitFor(WaitReason.STORAGE), ErrorPolicy.decide(ErrorKind.STORAGE, it))
            assertEquals(fail, ErrorPolicy.decide(ErrorKind.LOGIN_REQUIRED, it))
            assertEquals(fail, ErrorPolicy.decide(ErrorKind.GEO, it))
        }
        assertEquals(
            listOf(after(5_000), after(30_000), after(120_000), fail),
            (1..4).map { ErrorPolicy.decide(ErrorKind.EXPIRED, it) },
        )
        assertEquals(
            listOf(after(5_000), after(30_000), fail),
            (1..3).map { ErrorPolicy.decide(ErrorKind.UNKNOWN, it) },
        )
        listOf(ErrorKind.BOT_CHECK, ErrorKind.UNSUPPORTED, ErrorKind.NOT_FOUND, ErrorKind.ENGINE).forEach { kind ->
            assertEquals(listOf(update, fail), (1..2).map { ErrorPolicy.decide(kind, it) })
        }
        assertEquals(
            listOf(RetryDecision.RetryAfter(0, "bv*+ba/b"), fail),
            (1..2).map { ErrorPolicy.decide(ErrorKind.FORMAT_UNAVAILABLE, it) },
        )
    }
}
