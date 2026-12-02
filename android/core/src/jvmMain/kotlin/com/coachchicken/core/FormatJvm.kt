package com.coachchicken.core

import java.util.Locale

/** Unchanged from before the multiplatform move, so Android writes byte-for-byte what it always did. */
internal actual fun platformFormatFixed(v: Double, digits: Int): String = "%.${digits}f".format(Locale.ROOT, v)
