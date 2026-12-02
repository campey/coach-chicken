package com.coachchicken

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

/** The activity behind a Compose context (to lock the screen orientation). */
internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
