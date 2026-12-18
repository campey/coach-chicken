package com.coachchicken.core

/**
 * The session's options, remembered between launches in `options.txt` (docs/DATA.md): the pose detector's [model] ("heavy", "lite",
 * "full"), where it runs ([delegate]: "gpu", "cpu") and whether the [debugPictures] are taken. Null is "not chosen": the platform's
 * default stands.
 */
data class SessionOptions(val model: String? = null, val delegate: String? = null, val debugPictures: Boolean? = null) {
    /** One `name=value` line per chosen option. */
    fun encode(): String = buildString {
        model?.let { append("model=").append(it).append('\n') }
        delegate?.let { append("delegate=").append(it).append('\n') }
        debugPictures?.let { append("debug_pictures=").append(it).append('\n') }
    }

    companion object {
        /** The options in [text] (null: no file); lines it doesn't know, and values it can't read, are left out. */
        fun decode(text: String?): SessionOptions {
            val v = text.orEmpty().lines().mapNotNull { line ->
                val i = line.indexOf('=')
                if (line.startsWith("#") || i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
            }.toMap()
            return SessionOptions(
                model = v["model"]?.takeIf { it.isNotEmpty() },
                delegate = v["delegate"]?.takeIf { it.isNotEmpty() },
                debugPictures = when (v["debug_pictures"]) { "true" -> true; "false" -> false; else -> null },
            )
        }
    }
}
