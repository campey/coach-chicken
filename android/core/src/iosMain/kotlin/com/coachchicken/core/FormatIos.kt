package com.coachchicken.core

import platform.Foundation.NSString
import platform.Foundation.stringWithFormat

/** printf-style formatting through Foundation, which uses the POSIX locale (a '.' separator) unless asked to localise. */
internal actual fun platformFormatFixed(v: Double, digits: Int): String = NSString.stringWithFormat("%.${digits}f", v)
