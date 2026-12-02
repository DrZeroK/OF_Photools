package com.zerok.lighthub.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The user's background picture and its frosted copy. Glass surfaces draw their own patch of [frosted],
 * aligned to where [photo] sits on screen, so they look like blurred glass without a per-frame blur
 * (see the performance note in [LovelyTokens]).
 */
class Backdrop(val photo: ImageBitmap, val soft: ImageBitmap, val frosted: ImageBitmap) {
    /** Top-left and size of the full-screen background on screen; glass lines its patch up with these. */
    var origin by mutableStateOf(Offset.Zero)
    var size by mutableStateOf(IntSize.Zero)
}

val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/**
 * How tinted glass is over the background picture: 0 is clear (more of the picture, less blur),
 * 1 is tinted (nearly opaque). macOS Tahoe's Liquid Glass Clear / Tinted setting, as a slider.
 */
object GlassStyle {
    private const val KEY = "glass_tint"
    var tint by mutableFloatStateOf(0.5f)
        private set

    private fun prefs(context: Context) = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)

    fun load(context: Context) {
        tint = prefs(context).getFloat(KEY, 0.5f).coerceIn(0f, 1f)
    }

    fun set(context: Context, value: Float) {
        tint = value.coerceIn(0f, 1f)
        prefs(context).edit().putFloat(KEY, tint).apply()
    }
}

/** The background picture lives in app storage as one JPEG; null state means the default gradient. */
object Wallpaper {
    private const val LONG_SIDE = 1600

    /** The picture the whole app is showing; the activity provides it as [LocalBackdrop]. */
    var current by mutableStateOf<Backdrop?>(null)
        private set
    private var loaded = false

    private fun file(context: Context) = File(context.filesDir, "wallpaper.jpg")

    suspend fun load(context: Context) {
        if (loaded) return
        loaded = true
        current = withContext(Dispatchers.IO) {
            val file = file(context)
            val photo = if (file.exists()) BitmapFactory.decodeFile(file.path) else null
            photo?.let(::backdropOf)
        }
    }

    /** Copies the picked picture in, upright and no larger than needed, and shows it. */
    suspend fun set(context: Context, uri: Uri) {
        current = withContext(Dispatchers.IO) {
            val bitmap = decode(context, uri, LONG_SIDE)
            val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
            file(context).writeBytes(bytes)
            backdropOf(bitmap)
        }
    }

    fun reset(context: Context) {
        // Renamed, not deleted: the previous picture stays recoverable until the next reset.
        val file = file(context)
        if (file.exists()) file.renameTo(File(context.filesDir, "wallpaper-previous.jpg"))
        current = null
    }

    /** Decodes [uri] upright, scaled so its long side is at most [longSide]. */
    fun decode(context: Context, uri: Uri, longSide: Int): Bitmap =
        if (Build.VERSION.SDK_INT >= 28) {
            // ImageDecoder applies the EXIF rotation itself.
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val scale = longSide.toFloat() / max(info.size.width, info.size.height)
                if (scale < 1f) decoder.setTargetSize((info.size.width * scale).roundToInt(), (info.size.height * scale).roundToInt())
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            // shortcut: Android 8.x ignores EXIF rotation, so some camera photos come in sideways; add ExifInterface if that matters.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= longSide) sample *= 2
            context.contentResolver.openInputStream(uri)!!.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: error("unreadable image")
        }

    /** Centre-crops [source] to exactly [width]×[height] and encodes it as a JPEG no larger than [maxBytes]. */
    fun cropJpeg(source: Bitmap, width: Int, height: Int, maxBytes: Int): ByteArray {
        val scale = max(width.toFloat() / source.width, height.toFloat() / source.height)
        val cropW = (width / scale).roundToInt().coerceAtMost(source.width)
        val cropH = (height / scale).roundToInt().coerceAtMost(source.height)
        val cropped = Bitmap.createBitmap(source, (source.width - cropW) / 2, (source.height - cropH) / 2, cropW, cropH)
        val sized = Bitmap.createScaledBitmap(cropped, width, height, true)
        for (quality in intArrayOf(85, 75, 65, 55, 45)) {
            val bytes = ByteArrayOutputStream().also { sized.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
            if (bytes.size <= maxBytes) return bytes
        }
        error("image too detailed to fit")
    }

    private fun backdropOf(photo: Bitmap) =
        Backdrop(photo.asImageBitmap(), frost(photo, 240, passes = 1, radius = 1).asImageBitmap(), frost(photo).asImageBitmap())

    /** A small blurred copy; drawn scaled up it reads as glass (72 px wide ≈ frosted, 240 px ≈ Glisse's light 3 px blur). */
    private fun frost(photo: Bitmap, width: Int = 72, passes: Int = 3, radius: Int = 2): Bitmap {
        val height = max(1, (photo.height * width.toFloat() / photo.width).roundToInt())
        val small = Bitmap.createScaledBitmap(photo, width, height, true).copy(Bitmap.Config.ARGB_8888, true)
        val pixels = IntArray(width * height)
        small.getPixels(pixels, 0, width, 0, 0, width, height)
        repeat(passes) { boxBlur(pixels, width, height, radius) }
        small.setPixels(pixels, 0, width, 0, 0, width, height)
        return small
    }
}

/**
 * Window background: shows the wallpaper centre-cropped before Compose draws its first frame,
 * so resuming the app never flashes a blank page while the composition settles.
 */
class WallpaperDrawable(
    private val photo: Bitmap,
    private val scrim: Int,
) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        if (bounds.isEmpty || photo.isRecycled) return
        val scale = max(bounds.width() / photo.width.toFloat(), bounds.height() / photo.height.toFloat())
        val width = (photo.width * scale).roundToInt()
        val height = (photo.height * scale).roundToInt()
        val left = bounds.left + (bounds.width() - width) / 2
        val top = bounds.top + (bounds.height() - height) / 2
        canvas.drawBitmap(photo, null, Rect(left, top, left + width, top + height), paint)
        canvas.drawColor(scrim)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** One horizontal then one vertical box-blur pass over opaque ARGB [pixels]; three calls approximate a Gaussian. */
internal fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int) {
    val line = IntArray(max(width, height))
    fun pass(count: Int, length: Int, index: (Int, Int) -> Int) {
        for (row in 0 until count) {
            for (i in 0 until length) line[i] = pixels[index(row, i)]
            for (i in 0 until length) {
                var r = 0; var g = 0; var b = 0; var n = 0
                for (k in max(0, i - radius)..minOf(length - 1, i + radius)) {
                    val c = line[k]
                    r += c shr 16 and 0xff; g += c shr 8 and 0xff; b += c and 0xff; n++
                }
                pixels[index(row, i)] = (0xff shl 24) or (r / n shl 16) or (g / n shl 8) or (b / n)
            }
        }
    }
    pass(height, width) { row, i -> row * width + i }
    pass(width, height) { column, i -> i * width + column }
}
