package com.zerok.lighthub.data.places

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.zerok.lighthub.core.model.Spot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.util.UUID

/**
 * 我的点位仓库：SharedPreferences 存 JSON（和 HomeRepository 同一套路），
 * 参考图落在 filesDir/places/{spotId}/ 下，只存文件名不存绝对路径
 * （应用目录在不同系统版本上会变，存绝对路径迟早失效）。
 *
 * 全部数据都在本机，不上传、不参与同步。
 */
class PlaceRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("lighthub_places", Context.MODE_PRIVATE)
    private val _spots = MutableStateFlow(loadSpots())
    val spots: StateFlow<List<Spot>> = _spots.asStateFlow()

    fun upsert(spot: Spot) {
        update { list ->
            if (list.none { it.id == spot.id } && list.size >= MAX_SPOTS) list
            else list.filterNot { it.id == spot.id } + spot.copy(updatedAt = System.currentTimeMillis())
        }
    }

    fun remove(spotId: String) {
        update { list -> list.filterNot { it.id == spotId } }
        runCatching { photosDir(spotId).deleteRecursively() }
    }

    fun toggleStar(spotId: String) {
        update { list -> list.map { if (it.id == spotId) it.copy(star = !it.star) else it } }
    }

    /** 场景被删除时清掉引用，避免点位详情里指向一个不存在的场景。 */
    fun clearSceneRef(sceneId: String) {
        update { list -> list.map { if (it.sceneId == sceneId) it.copy(sceneId = null) else it } }
    }

    fun photosDir(spotId: String): File = File(File(context.filesDir, "places"), spotId)

    fun photoFile(spotId: String, name: String): File = File(photosDir(spotId), name)

    fun deletePhoto(spotId: String, name: String) {
        runCatching { photoFile(spotId, name).delete() }
    }

    /**
     * 导入一张参考图：长边压到 1600px、JPEG 85，存进点位目录。
     * 返回文件名；失败返回 null。
     */
    suspend fun importPhoto(spotId: String, uri: Uri): String? = withContext(Dispatchers.IO) {
        val bitmap = runCatching { decodeScaled(uri, MAX_EDGE_PX) }.getOrNull() ?: return@withContext null
        val dir = photosDir(spotId).apply { mkdirs() }
        val file = File(dir, "${UUID.randomUUID()}.jpg")
        val written = runCatching {
            file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out) }
        }.getOrDefault(false)
        bitmap.recycle()
        if (written) file.name else null
    }

    fun loadBitmap(spotId: String, name: String, maxEdge: Int): Bitmap? =
        runCatching { decodeScaled(Uri.fromFile(photoFile(spotId, name)), maxEdge) }.getOrNull()

    private fun decodeScaled(uri: Uri, maxEdge: Int): Bitmap? {
        val resolver = context.contentResolver
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // ImageDecoder 会自动读 EXIF 旋转信息，竖拍照片不会躺倒。
            val source = ImageDecoder.createSource(resolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val width = info.size.width
                val height = info.size.height
                val scale = maxEdge.toFloat() / maxOf(width, height).coerceAtLeast(1)
                if (scale < 1f) {
                    decoder.setTargetSize(
                        (width * scale).toInt().coerceAtLeast(1),
                        (height * scale).toInt().coerceAtLeast(1),
                    )
                }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        }
    }

    private fun update(transform: (List<Spot>) -> List<Spot>) {
        val next = transform(_spots.value)
        _spots.value = next
        prefs.edit().putString(KEY_SPOTS, JSONArray().apply { next.forEach { put(it.toJson()) } }.toString()).apply()
    }

    private fun loadSpots(): List<Spot> = runCatching {
        val raw = prefs.getString(KEY_SPOTS, null) ?: return emptyList()
        val array = JSONArray(raw)
        (0 until array.length()).map { Spot.fromJson(array.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    companion object {
        private const val KEY_SPOTS = "spots"
        private const val MAX_EDGE_PX = 1600
        private const val MAX_SPOTS = 2000
    }
}
