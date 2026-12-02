package com.coachchicken.core

/**
 * [v] with exactly [digits] decimals and a '.' separator, whatever the phone's locale: what the file formats and the pose log write.
 * NaN and infinities are spelled as the JVM spells them on every platform, so files read the same wherever they were written.
 */
internal fun formatFixed(v: Double, digits: Int): String = when {
    v.isNaN() -> "NaN"
    v == Double.POSITIVE_INFINITY -> "Infinity"
    v == Double.NEGATIVE_INFINITY -> "-Infinity"
    else -> platformFormatFixed(v, digits)
}

/** The platform's own fixed-decimal formatting (finite values only), in a locale-independent way. */
internal expect fun platformFormatFixed(v: Double, digits: Int): String
