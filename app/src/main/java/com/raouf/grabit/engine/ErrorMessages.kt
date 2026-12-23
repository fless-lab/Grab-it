package com.raouf.grabit.engine

import android.os.Build
import com.raouf.grabit.engine.model.ErrorKind

fun errorMessage(error: Throwable): String = errorMessage(ErrorClassifier.classify(error.message, error).name)

/** What went wrong and what to do next, in words for the user. */
fun errorMessage(kind: String?): String = when (ErrorKind.entries.firstOrNull { it.name == kind }) {
    ErrorKind.NETWORK -> "Can't reach the site. Check your connection, then retry."
    ErrorKind.EXPIRED -> "The site refused the download. Retry in a few minutes."
    ErrorKind.BOT_CHECK -> "The site wants proof that you are a person. Retry later, or sign in to it in Grab'it's browser and turn on \"Stay signed in\"."
    ErrorKind.LOGIN_REQUIRED -> "This content needs an account. Sign in to the site in Grab'it's browser, then retry."
    ErrorKind.GEO -> "This content is blocked in your region."
    ErrorKind.UNSUPPORTED -> "This link isn't supported."
    ErrorKind.FORMAT_UNAVAILABLE -> "This quality is no longer available. Pick another one."
    ErrorKind.STORAGE ->
        if (Build.VERSION.SDK_INT in 1..Build.VERSION_CODES.P) {
            "Couldn't save the file. Check your free space, and that Grab'it is allowed to use storage."
        } else {
            "Couldn't save the file. Check your free space and download folder."
        }
    ErrorKind.ENGINE -> "The download engine had a problem. Update it in Settings, then retry."
    ErrorKind.UNKNOWN, null -> "Something went wrong with this link. Retry in a moment."
}
