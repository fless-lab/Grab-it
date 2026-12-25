package com.raouf.grabit.engine

import com.raouf.grabit.engine.model.ErrorKind
import com.raouf.grabit.engine.model.RetryDecision
import com.raouf.grabit.engine.model.WaitReason
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

object ErrorClassifier {

    // Order matters: yt-dlp wraps storage/network causes in generic text, and its bot message also mentions cookies.
    private val patterns: List<Pair<ErrorKind, List<String>>> = listOf(
        ErrorKind.STORAGE to listOf("no space left on device", "[errno 28]", "enospc"),
        ErrorKind.NETWORK to listOf(
            "no address associated with hostname", "name or service not known",
            "temporary failure in name resolution", "failed to resolve", "timed out",
            "connection reset", "connection refused", "connection aborted",
            "network is unreachable", "no route to host", "remote end closed connection",
        ),
        ErrorKind.TORRENTS_BLOCKED to listOf("network blocks torrents"),
        ErrorKind.NO_SOURCES to listOf("nobody shares this torrent"),
        ErrorKind.BOT_CHECK to listOf("not a bot"),
        ErrorKind.GEO to listOf(
            "available in your country", "geo restricted", "geo-restricted", "available in your location",
        ),
        ErrorKind.FORMAT_UNAVAILABLE to listOf("requested format is not available"),
        ErrorKind.UNSUPPORTED to listOf("unsupported url", "no suitable extractor"),
        ErrorKind.LOGIN_REQUIRED to listOf(
            "video is private", "private video", "confirm your age", "login required", "log in", "cookies",
        ),
        ErrorKind.EXPIRED to listOf("http error 403", "http error 410", "http error 429", "rate-limited", "try again later"),
        ErrorKind.NOT_FOUND to listOf("does not exist", "video unavailable", "video is unavailable", "no longer available", "has been removed", "been deleted", "http error 404"),
        ErrorKind.ENGINE to listOf("failed to initialize", "ffmpeg not found", "ffprobe and ffmpeg not found"),
    )

    /** The site itself says that signing in is the way through. */
    fun asksToSignIn(error: Throwable): Boolean =
        classify(error.message, error).let { it == ErrorKind.LOGIN_REQUIRED || it == ErrorKind.BOT_CHECK }

    fun classify(raw: String?, cause: Throwable? = null): ErrorKind {
        val text = listOfNotNull(raw, cause?.message).joinToString("\n").lowercase().replace('’', '\'')
        patterns.firstOrNull { (_, needles) -> needles.any { it in text } }?.let { return it.first }
        if ("python" in text && "traceback" in text && "importerror" in text) return ErrorKind.ENGINE
        return when (cause) {
            is UnknownHostException, is SocketTimeoutException, is ConnectException, is SocketException -> ErrorKind.NETWORK
            else -> ErrorKind.UNKNOWN
        }
    }
}

object ErrorPolicy {

    private const val SOURCE_TRIES = 24
    private val expiredDelays = listOf(5_000L, 30_000L, 120_000L)
    private val unknownDelays = listOf(5_000L, 30_000L)

    /** [attempt] counts failures so far, 1 on the first failure. */
    fun decide(kind: ErrorKind, attempt: Int): RetryDecision = when (kind) {
        ErrorKind.NETWORK -> RetryDecision.WaitFor(WaitReason.NETWORK)
        ErrorKind.STORAGE -> RetryDecision.WaitFor(WaitReason.STORAGE)
        ErrorKind.EXPIRED -> backoff(expiredDelays, attempt)
        ErrorKind.UNKNOWN -> backoff(unknownDelays, attempt)
        ErrorKind.BOT_CHECK, ErrorKind.UNSUPPORTED, ErrorKind.NOT_FOUND, ErrorKind.ENGINE ->
            if (attempt <= 1) RetryDecision.RetryAfterEngineUpdate else RetryDecision.Fail
        ErrorKind.FORMAT_UNAVAILABLE ->
            if (attempt <= 1) RetryDecision.RetryAfter(0, fallbackFormat = Formats.COMPAT_DEFAULT) else RetryDecision.Fail
        // Whoever has it may come back in the evening
        ErrorKind.NO_SOURCES, ErrorKind.TORRENTS_BLOCKED -> if (attempt <= SOURCE_TRIES) RetryDecision.RetryAfter(300_000) else RetryDecision.Fail
        ErrorKind.LOGIN_REQUIRED, ErrorKind.GEO -> RetryDecision.Fail
    }

    private fun backoff(delays: List<Long>, attempt: Int): RetryDecision =
        delays.getOrNull(attempt - 1)?.let { RetryDecision.RetryAfter(it) } ?: RetryDecision.Fail
}
