package com.raouf.grabit.engine

import com.raouf.grabit.str
import com.raouf.grabit.R
import android.os.Build
import com.raouf.grabit.engine.model.ErrorKind

fun errorMessage(error: Throwable): String = errorMessage(ErrorClassifier.classify(error.message, error).name)

/** What went wrong and what to do next, in words for the user. */
fun errorMessage(kind: String?): String = when (ErrorKind.entries.firstOrNull { it.name == kind }) {
    ErrorKind.NETWORK -> str(R.string.cant_reach_the_site_check_your)
    ErrorKind.EXPIRED -> str(R.string.the_site_refused_the_download_retry)
    ErrorKind.BOT_CHECK -> str(R.string.the_site_wants_proof_that_you)
    ErrorKind.LOGIN_REQUIRED -> str(R.string.this_content_needs_an_account_sign)
    ErrorKind.GEO -> str(R.string.this_content_is_blocked_in_your)
    ErrorKind.UNSUPPORTED -> str(R.string.this_link_isnt_supported)
    ErrorKind.NOT_FOUND -> str(R.string.this_content_no_longer_exists)
    ErrorKind.FORMAT_UNAVAILABLE -> str(R.string.this_quality_is_no_longer_available)
    ErrorKind.NO_SOURCES -> str(R.string.nobody_shares_this_torrent)
    ErrorKind.TORRENTS_BLOCKED -> str(R.string.network_blocks_torrents)
    ErrorKind.STORAGE ->
        if (Build.VERSION.SDK_INT in 1..Build.VERSION_CODES.P) {
            str(R.string.couldnt_save_the_file_check_your)
        } else {
            str(R.string.couldnt_save_the_file_check_your_2)
        }
    ErrorKind.ENGINE -> str(R.string.the_download_engine_had_a_problem)
    ErrorKind.UNKNOWN, null -> str(R.string.something_went_wrong_with_this_link)
}
