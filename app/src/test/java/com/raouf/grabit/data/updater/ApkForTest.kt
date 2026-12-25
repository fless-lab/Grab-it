package com.raouf.grabit.data.updater

import org.junit.Assert.assertEquals
import org.junit.Test

class ApkForTest {
    private val all = listOf("app-armeabi-v7a-release.apk", "app-arm64-v8a-release.apk", "app-universal-release.apk", "app-x86_64-release.apk", "notes.txt")

    @Test
    fun eachPhoneGetsItsOwn() {
        assertEquals("app-arm64-v8a-release.apk", apkFor(listOf("arm64-v8a", "armeabi-v7a"), all))
        assertEquals("app-armeabi-v7a-release.apk", apkFor(listOf("armeabi-v7a"), all))
        assertEquals("app-x86_64-release.apk", apkFor(listOf("x86_64", "arm64-v8a"), all))
    }

    @Test
    fun othersGetTheOneForAll() {
        assertEquals("app-universal-release.apk", apkFor(listOf("x86"), all))
        assertEquals("app-release.apk", apkFor(listOf("arm64-v8a"), listOf("app-release.apk")))
        assertEquals(null, apkFor(listOf("arm64-v8a"), listOf("notes.txt")))
    }
}
