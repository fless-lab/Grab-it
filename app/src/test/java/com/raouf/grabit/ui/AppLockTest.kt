package com.raouf.grabit.ui

import com.raouf.grabit.ui.lock.AppLock
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockTest {
    private var time = 0L
    private val lock = AppLock { time }

    @Test
    fun startsLocked() = assertFalse(lock.unlocked)

    @Test
    fun shortAbsenceKeepsItOpen() {
        lock.unlock(); lock.onLeave(); time += 29_999; lock.onReturn()
        assertTrue(lock.unlocked)
    }

    @Test
    fun longAbsenceLocks() {
        lock.unlock(); lock.onLeave(); time += 30_000; lock.onReturn()
        assertFalse(lock.unlocked)
    }

    @Test
    fun longStayInsideDoesNotLock() {
        lock.unlock(); time += 3_600_000; lock.onReturn()
        assertTrue(lock.unlocked)
    }
}
