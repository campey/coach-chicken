package com.coachchicken.core

import kotlin.test.Test
import kotlin.test.assertEquals

/** The session's options, remembered between launches (options.txt): written and read back, and tolerant of what it doesn't know. */
class SessionOptionsTest {
    @Test fun roundTrip() {
        val o = SessionOptions(model = "lite", delegate = "cpu", debugPictures = true, saveLog = true)
        assertEquals(o, SessionOptions.decode(o.encode()))
    }

    @Test fun theFileIsLinesOfNameAndValue() {
        assertEquals("model=heavy\ndelegate=gpu\nsave_log=true\ndebug_pictures=false\n", SessionOptions("heavy", "gpu", false, saveLog = true).encode())
    }

    /** No file, a blank one, unknown lines or a half-written one: what is missing is null, so the platform's default stands. */
    @Test fun whatItDoesntKnowIsLeftToTheDefaults() {
        assertEquals(SessionOptions(), SessionOptions.decode(null))
        assertEquals(SessionOptions(), SessionOptions.decode(""))
        assertEquals(SessionOptions(model = "heavy"), SessionOptions.decode("# a comment\nmodel=heavy\ncolour=blue\ndebug_pictures=maybe\n"))
    }
}
