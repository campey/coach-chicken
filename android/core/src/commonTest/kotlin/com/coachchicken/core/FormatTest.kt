package com.coachchicken.core

import kotlin.test.Test
import kotlin.test.assertEquals

/** The numbers in the file formats and the pose log must read the same whichever platform wrote them. */
class FormatTest {
    @Test fun fixedDecimalsWithADot() {
        assertEquals("1.50", formatFixed(1.5, 2))
        assertEquals("0.333", formatFixed(1.0 / 3, 3))
        assertEquals("170.7", formatFixed(170.66, 1))
        assertEquals("12", formatFixed(12.4, 0))
        assertEquals("-0.25", formatFixed(-0.25, 2))
    }

    @Test fun notANumberAndInfinityAreSpelledTheSameEverywhere() {
        assertEquals("NaN", formatFixed(Double.NaN, 3))
        assertEquals("Infinity", formatFixed(Double.POSITIVE_INFINITY, 2))
        assertEquals("-Infinity", formatFixed(Double.NEGATIVE_INFINITY, 2))
    }
}
