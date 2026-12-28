package com.raouf.grabit

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat

/**
 * Android gathers an app's share entries under one icon with a small list. Direct share targets are shown side by side,
 * when the system chooses to.
 */
object ShareShortcuts {
    const val VIDEO = "video"
    const val SOUND = "sound"

    fun publish(context: Context) {
        push(context, VIDEO, R.string.app_name, R.mipmap.ic_launcher, rank = 0)
        push(context, SOUND, R.string.grabit_audio, R.mipmap.ic_launcher_sound, rank = 1)
    }

    private fun push(context: Context, id: String, label: Int, icon: Int, rank: Int) {
        val shortcut = ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(context.getString(label))
            .setIcon(IconCompat.createWithResource(context, icon))
            .setIntent(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN))
            .setCategories(setOf("com.raouf.grabit.category.SHARE"))
            .setRank(rank)
            .setLongLived(true)
            .build()
        try {
            ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
        } catch (_: RuntimeException) {
            // Refused while the phone is locked: the share sheet keeps the ordinary entry
        }
    }
}
