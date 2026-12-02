package com.example.savor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.URI
import javax.net.ssl.HttpsURLConnection

private const val MAX_PHOTO_BYTES = 5 * 1024 * 1024
private const val MAX_PHOTO_EDGE = 1200

internal fun recipePhotoFile(filesDir: File, id: Long) = File(filesDir, "recipe-photos/$id.jpg")

@Composable
internal fun RecipePhoto(id: Long, title: String) {
    val file = recipePhotoFile(LocalContext.current.filesDir, id)
    var photo by remember(file) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(file) {
        photo = withContext(Dispatchers.IO) {
            if (file.isFile) BitmapFactory.decodeFile(file.path) else null
        }
    }
    photo?.let {
        Image(
            bitmap = it.asImageBitmap(),
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp))
        )
    }
}

internal fun downloadRecipePhoto(source: URI): ByteArray? {
    var url = source
    repeat(3) {
        if (!url.isPublicHttps()) return null
        val connection = url.toURL().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            connection.setRequestProperty("Accept", "image/*")
            val status = connection.responseCode
            if (status in listOf(301, 302, 303, 307, 308)) {
                url = url.resolve(connection.getHeaderField("Location") ?: return null)
                return@repeat
            }
            if (status != 200 || connection.contentLengthLong > MAX_PHOTO_BYTES ||
                connection.contentType?.startsWith("image/", ignoreCase = true) != true) return null
            val bytes = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val size = input.read(buffer)
                    if (size == -1) break
                    if (output.size() + size > MAX_PHOTO_BYTES) return null
                    output.write(buffer, 0, size)
                }
                output.toByteArray()
            }
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            val edge = maxOf(options.outWidth, options.outHeight)
            if (options.outWidth <= 0 || options.outHeight <= 0 || edge > 16_000) return null
            options.inSampleSize = 1
            while (edge / options.inSampleSize > MAX_PHOTO_EDGE) options.inSampleSize *= 2
            options.inJustDecodeBounds = false
            val photo = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
            return try {
                val output = ByteArrayOutputStream()
                if (photo.compress(Bitmap.CompressFormat.JPEG, 85, output)) output.toByteArray() else null
            } finally {
                photo.recycle()
            }
        } finally {
            connection.disconnect()
        }
    }
    return null
}

private fun URI.isPublicHttps(): Boolean {
    val hostname = host ?: return false
    if (!scheme.equals("https", ignoreCase = true) || userInfo != null || port !in listOf(-1, 443) ||
        '.' !in hostname || hostname.none(Char::isLetter)) return false
    return InetAddress.getAllByName(hostname).all { address ->
        val bytes = address.address
        !address.isAnyLocalAddress && !address.isLoopbackAddress && !address.isLinkLocalAddress &&
            !address.isSiteLocalAddress && !address.isMulticastAddress &&
            !(bytes.size == 16 && (bytes[0].toInt() and 0xfe) == 0xfc) &&
            !(bytes.size == 4 && bytes[0].toInt() == 100 && (bytes[1].toInt() and 0xc0) == 64)
    }
}
