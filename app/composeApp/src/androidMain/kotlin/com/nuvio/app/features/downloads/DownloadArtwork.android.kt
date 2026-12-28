package com.nuvio.app.features.downloads

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Durable download-associated artwork: OS cache eviction does not remove it.
internal object AndroidDownloadArtwork {
    private const val MAX_BYTES = 8 * 1024 * 1024
    private val client = OkHttpClient.Builder()
        .callTimeout(8, TimeUnit.SECONDS)
        .connectTimeout(5, TimeUnit.SECONDS)
        .build()
    private val locks = ConcurrentHashMap<String, Mutex>()

    private fun hash(value: String) = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun directory(context: Context) = File(context.filesDir, "download-artwork")
    private fun key(item: DownloadItem) = hash(item.fileName)
    private fun posterUrls(item: DownloadItem) = listOfNotNull(item.poster, item.background).distinct()
    private fun episodeUrls(item: DownloadItem) = listOfNotNull(item.episodeThumbnail, item.poster, item.background).distinct()
    private fun artworkFile(context: Context, item: DownloadItem, url: String) =
        File(directory(context), key(item) + "-" + hash(url) + ".jpg")

    suspend fun save(context: Context, item: DownloadItem) {
        load(context, item, seriesPoster = true)
        if (item.isEpisode && item.episodeThumbnail != null) load(context, item, seriesPoster = false)
    }

    suspend fun load(context: Context, item: DownloadItem, seriesPoster: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        val urls = if (seriesPoster || !item.isEpisode) posterUrls(item) else episodeUrls(item)
        // Prefer locally stored artwork, even when the device has no network.
        for (url in urls) {
            val file = artworkFile(context, item, url)
            if (file.isFile) BitmapFactory.decodeFile(file.path)?.let { return@withContext it }
        }
        for (url in urls) {
            if (!url.startsWith("https://") && !url.startsWith("http://")) continue
            val file = artworkFile(context, item, url)
            val lock = locks.getOrPut(file.name) { Mutex() }
            val bitmap = lock.withLock {
                if (file.isFile) BitmapFactory.decodeFile(file.path)?.let { return@withLock it }
                fetch(url, file)
            }
            if (bitmap != null) return@withContext bitmap
        }
        null
    }

    private fun fetch(url: String, target: File): Bitmap? {
        return runCatching {
        val bytes = client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            if (body.contentLength() > MAX_BYTES) return null
            val output = ByteArrayOutputStream()
            body.byteStream().use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count == -1) break
                    if (output.size() + count > MAX_BYTES) return null
                    output.write(buffer, 0, count)
                }
            }
            output.toByteArray()
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1000) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inSampleSize = sample
        }) ?: return null
        if (!target.parentFile!!.isDirectory && !target.parentFile!!.mkdirs()) return bitmap
        val temp = File.createTempFile("artwork-", ".tmp", target.parentFile)
        try {
            temp.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it)) }
            check(temp.renameTo(target))
        } finally {
            temp.delete()
        }
        bitmap
        }.getOrNull()
    }

    fun remove(context: Context, item: DownloadItem) {
        directory(context).listFiles()?.filter { it.name.startsWith(key(item) + "-") }?.forEach { it.delete() }
    }
}

@Composable
internal actual fun DownloadArtwork(item: DownloadItem, seriesPoster: Boolean, modifier: Modifier) {
    val context = LocalContext.current.applicationContext
    // Also backfills old downloads when this screen is opened with a connection.
    val artwork by produceState<ImageBitmap?>(null, item.fileName, item.poster, item.episodeThumbnail, item.status, seriesPoster) {
        value = AndroidDownloadArtwork.load(context, item, seriesPoster)?.asImageBitmap()
    }
    Box(
        modifier = modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        artwork?.let { bitmap ->
            Image(bitmap = bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } ?: Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
