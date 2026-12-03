package com.coachchicken.core

/**
 * A test fixture from `src/commonTest/resources`, by file name. The files are compiled into the test code by the
 * `generateFixtures` Gradle task, so the real-plank tests read them the same way on the JVM and on iOS.
 */
internal fun readFixture(name: String): String =
    fixtureFiles[name] ?: error("No fixture '$name'. Fixtures live in core/src/commonTest/resources.")
