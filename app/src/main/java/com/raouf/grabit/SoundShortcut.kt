package com.raouf.grabit

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat

/**
 * Android gathers an app's share entries under one icon with a small list. A direct share target is shown on its own,
 * when the system chooses to.
 */
object SoundShortcut {
    const val ID = "sound"

    fun publish(context: Context) {
        val shortcut = ShortcutInfoCompat.Builder(context, ID)
            .setShortLabel(context.getString(R.string.grabit_audio))
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher_sound))
            .setIntent(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN))
            .setCategories(setOf("com.raouf.grabit.category.SOUND"))
            .setLongLived(true)
            .build()
        try {
            ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
        } catch (_: RuntimeException) {
            // Refused while the phone is locked: the share sheet keeps the ordinary entry
        }
    }
}
