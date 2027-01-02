package com.dailyworks.apnalaundry.data.assistant

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import android.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/** A photo or file the owner picked, ready to send. */
class AskPicked(val bytes: ByteArray, val mime: String, val name: String)

/** The photos and files of the chat: what the owner picks is made small enough to send, what came is kept in the cache. */
class AskFiles(private val context: Context, private val server: AskServer) {
    private val dir get() = File(context.cacheDir, DIR).apply { mkdirs() }
    private val pictures = LruCache<String, Bitmap>(24)

    /** null = it can't be read; an [AssistantException] "too_big" = it is a file over the limit. */
    suspend fun picked(uri: Uri): AskPicked? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty().substringAfterLast('/')
        val mime = resolver.getType(uri) ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
        if (mime.startsWith("image/")) return@withContext photo(uri)?.let { AskPicked(it, "image/jpeg", name.substringBeforeLast('.').ifBlank { "photo" } + ".jpg") }
        val bytes = runCatching { resolver.openInputStream(uri)?.use { s -> s.readNBytesCompat(MAX_BYTES + 1) } }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return@withContext null
        if (bytes.size > MAX_BYTES) throw AssistantException("too_big")
        AskPicked(bytes, mime, name.ifBlank { "file" })
    }

    /** Upright, at most [MAX_SIDE] on its long side: small writing on a bill stays readable, and a slow network takes it. */
    private fun photo(uri: Uri): ByteArray? = runCatching {
        val resolver = context.contentResolver
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, size) }
        if (size.outWidth <= 0 || size.outHeight <= 0) return null
        var sample = 1
        while (maxOf(size.outWidth, size.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val raw = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
        val turn = runCatching {
            resolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f
                }
            }
        }.getOrNull() ?: 0f
        val k = minOf(1f, MAX_SIDE.toFloat() / maxOf(raw.width, raw.height))
        val upright = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postScale(k, k); postRotate(turn) }, true)
        // A see-through PNG on white, not on black.
        val flat = Bitmap.createBitmap(upright.width, upright.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply { drawColor(Color.WHITE); drawBitmap(upright, 0f, 0f, null) }
        ByteArrayOutputStream().also { flat.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }.getOrNull()

    /** A picture of the chat as it goes out, under the id it is sent by. */
    fun keep(clientId: String, bytes: ByteArray) { runCatching { File(dir, safe(clientId)).writeBytes(bytes) } }

    /** The picture of a message: this phone's own copy, else the server's. null = it isn't kept any more. */
    suspend fun picture(key: String, messageId: String?): Bitmap? = withContext(Dispatchers.IO) {
        pictures.get(key)?.let { return@withContext it }
        val bytes = bytesOf(key, messageId) ?: return@withContext null
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()?.also { pictures.put(key, it) }
    }

    private suspend fun bytesOf(key: String, messageId: String?): ByteArray? {
        val f = File(dir, safe(key))
        if (f.exists() && f.length() > 0) return f.readBytes()
        val bytes = messageId?.let { server.download(it) } ?: return null
        f.writeBytes(bytes)
        return bytes
    }

    /** A file of the chat under its own name, for the app that opens it. */
    suspend fun fileUri(m: AskMessage): Uri? = withContext(Dispatchers.IO) {
        val bytes = bytesOf(m.clientId.ifEmpty { m.id }, m.id) ?: return@withContext null
        val name = m.file?.name?.takeIf { it.isNotBlank() } ?: ("file." + (MimeTypeMap.getSingleton().getExtensionFromMimeType(m.file?.mime) ?: if (m.kind == "photo") "jpg" else "pdf"))
        val f = File(File(dir, "open/${safe(m.id)}").apply { mkdirs() }, name.replace(Regex("[\\\\/:*?\"<>|\\n]"), " ").take(100))
        if (!f.exists() || f.length() != bytes.size.toLong()) f.writeBytes(bytes)
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
    }

    /** Where the camera puts a photo for the chat. */
    fun cameraUri(): Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(File(context.cacheDir, "camera").apply { mkdirs() }, "ask.jpg"))

    fun clear() { pictures.evictAll(); runCatching { dir.deleteRecursively() } }

    private fun safe(s: String) = s.replace(Regex("[^\\w-]"), "_")

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
        while (out.size() < max) { val n = read(buf, 0, minOf(buf.size, max - out.size())); if (n < 0) break; out.write(buf, 0, n) }
        return out.toByteArray()
    }

    companion object {
        private const val DIR = "ask"
        private const val MAX_SIDE = 2000
        /** The server takes 6 MB. */
        private const val MAX_BYTES = 5_900_000

        /** Opens (or hands on) a file of the chat; false = no app on the phone can. */
        fun open(context: Context, uri: Uri, mime: String, share: Boolean): Boolean = runCatching {
            val it = (if (share) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uri).setType(mime) else Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(if (share) Intent.createChooser(it, null) else it)
        }.isSuccess
    }
}
