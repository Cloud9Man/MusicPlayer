package com.noize.sonora

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import kotlin.math.max
import kotlin.math.min

object CustomAssetStore {
    val slots = listOf("Background", "Album placeholder", "Progress thumb", "Home icon", "Library icon", "EQ icon", "Theme icon", "Settings icon")
    private fun key(slot: String) = slot.lowercase().replace(Regex("[^a-z]+"), "_").trim('_')
    private fun folder(context: Context) = File(context.filesDir, "custom_assets").apply { mkdirs() }
    fun path(context: Context, slot: String): String = File(folder(context), "${key(slot)}.png").takeIf { it.exists() }?.absolutePath.orEmpty()
    fun has(context: Context, slot: String) = path(context, slot).isNotBlank()

    fun import(context: Context, slot: String, uri: Uri): File {
        val target = File(folder(context), "${key(slot)}_source")
        context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
            ?: throw IllegalStateException("Could not read the selected image")
        return target
    }

    fun saveCrop(context: Context, slot: String, zoom: Float, focusX: Float, focusY: Float): String {
        val source = File(folder(context), "${key(slot)}_source")
        require(source.exists()) { "Choose an image first" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "The selected image could not be decoded" }
        val targetWidth = if (slot == "Background") 1080 else 512
        val targetHeight = if (slot == "Background") 1920 else 512
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetWidth && bounds.outHeight / (sample * 2) >= targetHeight) sample *= 2
        val bitmap = BitmapFactory.decodeFile(source.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IllegalStateException("The selected image could not be decoded")
        try {
            val wantedRatio = targetWidth.toFloat() / targetHeight
            val zoomedWidth = min(bitmap.width.toFloat(), bitmap.height * wantedRatio) / zoom.coerceIn(1f, 3f)
            val zoomedHeight = zoomedWidth / wantedRatio
            val cropWidth = zoomedWidth.toInt().coerceIn(1, bitmap.width)
            val cropHeight = zoomedHeight.toInt().coerceIn(1, bitmap.height)
            val maxLeft = (bitmap.width - cropWidth).coerceAtLeast(0)
            val maxTop = (bitmap.height - cropHeight).coerceAtLeast(0)
            val left = (maxLeft * focusX.coerceIn(0f, 1f)).toInt()
            val top = (maxTop * focusY.coerceIn(0f, 1f)).toInt()
            val crop = Bitmap.createBitmap(bitmap, left, top, cropWidth, cropHeight)
            try {
                val resized = Bitmap.createScaledBitmap(crop, targetWidth, targetHeight, true)
                try { File(folder(context), "${key(slot)}.png").outputStream().use { resized.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                finally { if (resized !== crop) resized.recycle() }
            } finally { if (crop !== bitmap) crop.recycle() }
        } finally { bitmap.recycle() }
        return path(context, slot)
    }

    fun reset(context: Context, slot: String) {
        val dir = folder(context)
        listOf("${key(slot)}.png", "${key(slot)}_source").forEach { name -> File(dir, name).delete() }
    }
}
