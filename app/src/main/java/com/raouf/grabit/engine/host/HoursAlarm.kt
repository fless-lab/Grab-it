package com.raouf.grabit.engine.host

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.raouf.grabit.engine.model.Clock
import com.raouf.grabit.engine.model.EngineSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

/** Before Android 14, wakes a sleeping phone when the hours chosen for downloads begin. */
@Singleton
class HoursAlarm @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val settings: EngineSettings,
    private val clock: Clock,
) {
    val rings = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    suspend fun set() {
        val from = settings.hours()?.from ?: return
        val at = nextAt(from, Instant.ofEpochMilli(clock.now()).atZone(ZoneId.systemDefault()))
        ctx.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(),
            PendingIntent.getBroadcast(
                ctx, 0, Intent(ctx, EngineActionReceiver::class.java).setAction(EngineActionReceiver.HOURS),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
    }

    companion object {
        /** The next time the clock shows [minute], in minutes of the day. */
        fun nextAt(minute: Int, now: ZonedDateTime): ZonedDateTime {
            val today = now.withHour(minute / 60).withMinute(minute % 60).withSecond(0).withNano(0)
            return if (today.isAfter(now)) today else today.plusDays(1)
        }
    }
}
