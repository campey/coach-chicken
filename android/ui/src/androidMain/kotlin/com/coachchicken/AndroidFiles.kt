package com.coachchicken

import android.content.Context
import java.io.File

/** The app's private files on Android (Context.filesDir), the same place they have always been. */
class AndroidFiles(context: Context) : TextFiles {
    private val root = context.filesDir

    @Synchronized override fun read(path: String): String? = File(root, path).takeIf { it.isFile }?.readText()

    @Synchronized override fun write(path: String, text: String) {
        val f = File(root, path)
        f.parentFile?.mkdirs()
        f.writeText(text)
    }

    @Synchronized override fun append(path: String, text: String) {
        val f = File(root, path)
        f.parentFile?.mkdirs()
        f.appendText(text)
    }

    @Synchronized override fun list(dir: String): List<String> =
        File(root, dir).listFiles { f -> f.isFile }?.map { it.name }?.sorted() ?: emptyList()
}
