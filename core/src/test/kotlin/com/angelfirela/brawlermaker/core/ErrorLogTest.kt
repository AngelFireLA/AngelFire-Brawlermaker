package com.angelfirela.brawlermaker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ErrorLogTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun `keeps problems and stays small`() {
        val log = ErrorLog(File(temp.root, "new folder/errors.txt"), "Brawler Maker test, a phone")
        assertTrue(log.isEmpty)
        log.add("Building the game", IllegalStateException("first", OutOfMemoryError("no room")))
        val text = log.file.readText()
        for (part in listOf("Building the game", "Brawler Maker test, a phone", "IllegalStateException: first", "Caused by: java.lang.OutOfMemoryError: no room", "ErrorLogTest.kt")) {
            assertTrue(part, part in text)
        }
        repeat(300) { log.add("Again", IllegalStateException("problem $it")) }
        assertTrue("problem 299" in log.file.readText())
        assertTrue(log.file.length() < 300_000)
    }

    @Test fun `remembers a crash once and leaves the rest to the system`() {
        val usual = Thread.getDefaultUncaughtExceptionHandler()
        var passedOn: Throwable? = null
        try {
            Thread.setDefaultUncaughtExceptionHandler { _, error -> passedOn = error }
            val log = ErrorLog(File(temp.root, "errors.txt"), "")
            assertFalse(log.crashed())
            log.catchCrashes()
            Thread { throw IllegalStateException("boom") }.apply { start(); join() }
            assertEquals("boom", passedOn?.message)
            val next = ErrorLog(log.file, "")
            assertTrue("boom" in next.file.readText())
            assertTrue(next.crashed())
            assertFalse(next.crashed())
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(usual)
        }
    }
}
