package com.example.savor

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

class RecipePhotoProvider : FileProvider()

internal class TakeRecipePhoto : ActivityResultContracts.TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent = super.createIntent(context, input).apply {
        clipData = ClipData.newRawUri("Recipe photo", input)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }
}

internal class RecipeCamera(private val context: Context) {
    private val captureDirectory = File(context.cacheDir, "recipe-camera")

    fun newCapture(): File {
        captureDirectory.mkdirs()
        return File.createTempFile("capture-", ".jpg", captureDirectory)
    }

    fun captureFile(name: String): File = File(captureDirectory, name)
    fun captureUri(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.recipe-photos", file)
}

internal fun cameraPhotoJpeg(file: File): ByteArray {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
    val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: throw IOException("The camera returned an unreadable image.")
    val orientation = try {
        ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    }
    val transform = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
        }
    }
    var photo = bitmap
    try {
        if (!transform.isIdentity) {
            photo = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, true)
        }
        return ByteArrayOutputStream().use { output ->
            if (!photo.compress(Bitmap.CompressFormat.JPEG, 88, output)) throw IOException("The photo couldn't be saved.")
            output.toByteArray()
        }
    } finally {
        if (photo !== bitmap) photo.recycle()
        bitmap.recycle()
    }
}
