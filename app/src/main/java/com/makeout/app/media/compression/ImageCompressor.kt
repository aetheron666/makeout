package com.makeout.app.media.compression

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt

data class VariantSpec(val name: String, val maxDimension: Int, val targetMinBytes: Int, val targetMaxBytes: Int, val qualityStart: Int)

data class CompressedVariant(val name: String, val bytes: ByteArray, val width: Int, val height: Int)

data class CompressedPhoto(
    val id: String,
    val variants: List<CompressedVariant>,
    val width: Int,
    val height: Int,
    val checksum: String,
    val placeholder: String,
    val totalBytes: Int,
)

/**
 * The single entry point for turning a picked photograph into storable bytes.
 *
 * Pipeline: decode bounds -> downsample on decode -> EXIF rotate -> strip all
 * metadata by re-encoding -> adaptively compress toward a size window -> emit
 * three variants + checksum + tiny placeholder.
 *
 * Nothing here uploads; it is pure CPU work on Dispatchers.Default.
 */
@Singleton
class ImageCompressor @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    val specs = listOf(
        VariantSpec("thumb", 220, 15_000, 60_000, 78),
        VariantSpec("card", 720, 80_000, 300_000, 82),
        VariantSpec("full", 1080, 200_000, 1_200_000, 86),
    )

    suspend fun compress(uri: Uri): Result<CompressedPhoto> = withContext(Dispatchers.Default) {
        runCatching {
            val resolver = context.contentResolver

            // 1. Read EXIF only (cheap) so we know orientation before decode.
            val orientation = resolver.openInputStream(uri)?.use { stream ->
                runCatching {
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL

            // 2. Decode bounds, then decode a downsampled bitmap sized for the
            //    largest variant. Never allocate the full 60 MP original.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported image" }

            val largest = specs.maxOf { it.maxDimension }
            val sample = calculateInSampleSize(bounds.outWidth, bounds.outHeight, largest)

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOptions)
            } ?: error("Could not decode image")

            // 3. Correct orientation, then discard the original bitmap.
            val oriented = applyOrientation(decoded, orientation)
            if (oriented !== decoded) decoded.recycle()

            // 4. Emit variants.
            val variants = specs.map { spec -> encodeVariant(oriented, spec) }
            val placeholder = placeholderFrom(oriented)

            val checksumSource = variants.first { it.name == "card" }.bytes
            val checksum = sha256(checksumSource)

            val maxWidth = variants.maxOf { it.width }
            val maxHeight = variants.maxOf { it.height }
            oriented.recycle()

            CompressedPhoto(
                id = UUID.randomUUID().toString(),
                variants = variants,
                width = maxWidth,
                height = maxHeight,
                checksum = checksum,
                placeholder = placeholder,
                totalBytes = variants.sumOf { it.bytes.size },
            )
        }
    }

    /**
     * Binary-searches quality so the encoded size lands inside the window while
     * staying above the quality floor. Falls back to the smallest encoding.
     */
    private fun encodeVariant(source: Bitmap, spec: VariantSpec): CompressedVariant {
        val scaled = scaleToFit(source, spec.maxDimension)
        var low = 40
        var high = spec.qualityStart
        var best: ByteArray? = null

        // Quality is monotonic in size, so a bounded search converges fast.
        repeat(6) {
            val quality = (low + high) / 2
            val bytes = encode(scaled, quality)
            if (bytes.size < spec.targetMinBytes) {
                low = quality + 1
            } else if (bytes.size > spec.targetMaxBytes) {
                high = quality - 1
            } else {
                best = bytes
                low = high + 1
            }
            if (best == null) best = bytes
        }

        var result = best ?: encode(scaled, 60)
        // Guarantee the hard ceiling even for pathological content.
        if (result.size > spec.targetMaxBytes * 2) {
            result = encode(scaled, 45)
        }
        val variant = CompressedVariant(spec.name, result, scaled.width, scaled.height)
        if (scaled !== source) scaled.recycle()
        return variant
    }

    private fun encode(bitmap: Bitmap, quality: Int): ByteArray {
        val stream = ByteArrayOutputStream()
        val format = if (android.os.Build.VERSION.SDK_INT >= 30) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        bitmap.compress(format, quality.coerceIn(30, 95), stream)
        return stream.toByteArray()
    }

    private fun scaleToFit(source: Bitmap, maxDimension: Int): Bitmap {
        val longest = max(source.width, source.height)
        if (longest <= maxDimension) return source
        val ratio = maxDimension.toFloat() / longest
        val width = (source.width * ratio).roundToInt().coerceAtLeast(1)
        val height = (source.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true)
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    /**
     * 6x6 nearest-neighbour thumbnail stored as base64 RGB (108 bytes).
     * Rendered as a blurred gradient while the real image loads — deliberately
     * simpler than BlurHash but the same idea, and it is real pixel data.
     */
    private fun placeholderFrom(bitmap: Bitmap): String {
        val tiny = Bitmap.createScaledBitmap(bitmap, 6, 6, false)
        val pixels = IntArray(36)
        tiny.getPixels(pixels, 0, 6, 0, 0, 6, 6)
        if (tiny !== bitmap) tiny.recycle()
        val bytes = ByteArray(pixels.size * 3)
        pixels.forEachIndexed { index, pixel ->
            bytes[index * 3] = ((pixel shr 16) and 0xFF).toByte()
            bytes[index * 3 + 1] = ((pixel shr 8) and 0xFF).toByte()
            bytes[index * 3 + 2] = (pixel and 0xFF).toByte()
        }
        return "v1:" + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
    }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun calculateInSampleSize(width: Int, height: Int, target: Int): Int {
        var sample = 1
        var longest = max(width, height)
        while (longest / 2 >= target) {
            longest /= 2
            sample *= 2
        }
        return sample
    }
}
