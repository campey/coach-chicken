package com.coachchicken

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
actual fun LockOrientation(lock: ScreenLock?) {
    val activity = LocalContext.current.findActivity()
    DisposableEffect(lock) {
        activity?.requestedOrientation = when (lock) {
            ScreenLock.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            ScreenLock.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            null -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
}

@Composable
actual fun PlatformBackHandler(onBack: () -> Unit) = BackHandler(onBack = onBack)

@Composable
actual fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
actual fun rememberCardSharer(): suspend (ImageBitmap, String) -> Unit {
    val context = LocalContext.current
    return remember(context) { { picture, text -> shareCard(context, picture.asAndroidBitmap(), text) } }
}

/** Writes the card picture to the cache and opens the share sheet with it (the app's FileProvider, `<applicationId>.files`). */
private suspend fun shareCard(context: Context, bitmap: Bitmap, text: String) {
    val file = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        File(dir, "plank.png").also { f -> FileOutputStream(f).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, text)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, null))
}

@Composable
actual fun rememberTextFileSaver(): suspend (String, String) -> String? {
    val context = LocalContext.current
    return remember(context) { { name, text -> saveTextFile(context, name, text) } }
}

/** Into Downloads/Aura Farm through MediaStore (no permission needed from Android 10); before that, the app's own folder. */
private suspend fun saveTextFile(context: Context, name: String, text: String): String? = withContext(Dispatchers.IO) {
    runCatching {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
                put(android.provider.MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/Aura Farm")
            }
            val uri = context.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
            context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } ?: return@runCatching null
            "Downloads/Aura Farm/$name"
        } else {
            val dir = context.getExternalFilesDir(null) ?: return@runCatching null
            File(dir, name).writeText(text)
            File(dir, name).path
        }
    }.onFailure { android.util.Log.w("AuraFarm", "pose log not saved", it) }.getOrNull()
}

@Composable
actual fun rememberDebugScreenshot(): ((label: String) -> Unit)? {
    val context = LocalContext.current
    val activity = context.findActivity()
    val debuggable = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
    if (!debuggable || android.os.Build.VERSION.SDK_INT < 29) return null
    return remember(activity) {
        { label: String ->
            val window = activity?.window
            val decor = window?.decorView
            if (window != null && decor != null && decor.width > 0 && decor.height > 0 && android.os.Build.VERSION.SDK_INT >= 29) {
                // PixelCopy reads what the screen shows, the 3D TextureView included (drawing the view tree wouldn't)
                val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
                android.view.PixelCopy.request(window, bitmap, { result ->
                    if (result == android.view.PixelCopy.SUCCESS) Thread { saveDebugImage(context, bitmap, "aura-farm-$label-screen") }.start()
                }, android.os.Handler(android.os.Looper.getMainLooper()))
                DebugCamera.request(context, label) // and what the camera saw at the same moment
            }
        }
    }
}

@Composable
actual fun rememberDebugCameraFrame(): ((label: String) -> Unit)? {
    val context = LocalContext.current
    val debuggable = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
    if (!debuggable || android.os.Build.VERSION.SDK_INT < 29) return null
    return remember(context) { { label: String -> DebugCamera.request(context, label) } }
}

/**
 * A debug picture, kept in memory as a JPEG until the session's bundle is saved ([rememberDebugBundleSaver]): saved one by one into
 * Downloads they were a dozen files a plank to pick out (and in Pictures they filled the owner's gallery).
 */
fun saveDebugImage(context: Context, bitmap: Bitmap, name: String, jpeg: Boolean = false) {
    runCatching {
        val out = java.io.ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        DebugBundle.add("$name-${System.currentTimeMillis()}.jpg", out.toByteArray())
    }.onFailure { android.util.Log.w("AuraFarm", "debug image not kept", it) }
}

/** The session's debug pictures, waiting to be saved with the pose log as one zip. */
object DebugBundle {
    private val files = ArrayList<Pair<String, ByteArray>>()
    @Synchronized fun add(name: String, bytes: ByteArray) { files += name to bytes }
    @Synchronized fun take(): List<Pair<String, ByteArray>> = files.toList().also { files.clear() }
}

@Composable
actual fun rememberDebugBundleSaver(): (suspend (name: String, log: String) -> String?)? {
    val context = LocalContext.current
    val debuggable = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
    if (!debuggable || android.os.Build.VERSION.SDK_INT < 29) return null
    return remember(context) { { name, log -> saveDebugBundle(context, name, log) } }
}

/** [log] and the pictures [DebugBundle] holds, as [name].zip in Downloads/Aura Farm (through MediaStore). */
private suspend fun saveDebugBundle(context: Context, name: String, log: String): String? = withContext(Dispatchers.IO) {
    val pictures = DebugBundle.take()
    runCatching {
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Downloads.DISPLAY_NAME, "$name.zip")
            put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/Aura Farm")
        }
        val uri = context.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
        context.contentResolver.openOutputStream(uri)?.use { raw ->
            java.util.zip.ZipOutputStream(raw).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("$name.txt")); zip.write(log.toByteArray()); zip.closeEntry()
                for ((file, bytes) in pictures) { zip.putNextEntry(java.util.zip.ZipEntry(file)); zip.write(bytes); zip.closeEntry() }
            }
        } ?: return@runCatching null
        "Downloads/Aura Farm/$name.zip"
    }.onFailure { android.util.Log.w("AuraFarm", "debug bundle not saved", it) }.getOrNull()
}

/**
 * The camera's own frame at each debug screenshot (debug builds only): the screen grab asks ([request]) and the camera's analyser
 * saves its next frame ([take]), upright and as the camera saw it (not mirrored), so the person can be compared with the skeleton.
 * It is a photo of the player: it stays on the phone, beside the screenshots.
 */
object DebugCamera {
    // asked for, not yet taken: a screenshot's and a timed frame's can fall on the same moment, so each is kept
    private val pending = java.util.concurrent.ConcurrentLinkedQueue<Pair<Context, String>>()

    fun request(context: Context, label: String) { pending.add(context.applicationContext to label) }

    /** Called with each upright camera frame; saves it once for each request waiting. */
    fun take(frame: Bitmap) {
        if (pending.isEmpty()) return
        val asked = generateSequence { pending.poll() }.toList()
        val copy = frame.copy(Bitmap.Config.ARGB_8888, false) ?: return
        Thread { asked.forEach { (context, label) -> saveDebugImage(context, copy, "aura-farm-$label-camera") } }.start()
    }
}
