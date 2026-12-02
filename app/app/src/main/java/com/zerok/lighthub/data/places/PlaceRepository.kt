package com.zerok.lighthub.data.places

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.zerok.lighthub.core.model.CollectionCatalog
import com.zerok.lighthub.core.model.CollectionLogic
import com.zerok.lighthub.core.model.CollectOutcome
import com.zerok.lighthub.core.model.CollectSummary
import com.zerok.lighthub.core.model.PlaceCollection
import com.zerok.lighthub.core.model.Spot
import com.zerok.lighthub.core.model.SpotRules
import com.zerok.lighthub.core.model.Studio
import com.zerok.lighthub.core.model.StudioDirectory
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
 * 两张逻辑表共用同一个 prefs 文件、两个独立 key：
 * - `spots`       我的点位（地图上真实存在的点）
 * - `collections` 地点合集（模板，不直接上图；收录后复制进 spots）
 *
 * 全部数据都在本机，不上传、不参与同步。
 */
class PlaceRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("lighthub_places", Context.MODE_PRIVATE)
    private val _spots = MutableStateFlow(loadSpots())
    val spots: StateFlow<List<Spot>> = _spots.asStateFlow()

    private val _collections = MutableStateFlow(loadCollections())
    val collections: StateFlow<List<PlaceCollection>> = _collections.asStateFlow()

    /**
     * 影棚公开目录：随 App 打包的只读数据（`assets/places/studios.json`），不联网、不写回。
     * 没有这个文件 = 目录为空；没有可核对来源的条目在解析时被丢弃（§4.21）。
     */
    val studios: List<Studio> by lazy {
        val raw = runCatching { context.assets.open(STUDIO_ASSET).bufferedReader().use { it.readText() } }.getOrNull()
        raw?.let { StudioDirectory.parse(it).studios }.orEmpty()
    }

    // 收藏只存影棚 id，属于本机私有数据，与目录分开放
    private val _studioStars = MutableStateFlow(prefs.getStringSet(KEY_STUDIO_STARS, emptySet()).orEmpty())
    val studioStars: StateFlow<Set<String>> = _studioStars.asStateFlow()

    fun toggleStudioStar(id: String) {
        val next = _studioStars.value.let { if (id in it) it - id else it + id }
        _studioStars.value = next
        prefs.edit().putStringSet(KEY_STUDIO_STARS, next).apply()
    }

    /** 返回 false = 新点位已到 [MAX_SPOTS] 上限，没有写入。 */
    fun upsert(spot: Spot): Boolean {
        val next = SpotRules.upsert(_spots.value, spot, MAX_SPOTS, System.currentTimeMillis()) ?: return false
        update { next }
        return true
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

    // ---- 地点合集（第二张表） ------------------------------------------------

    fun upsertCollection(collection: PlaceCollection) {
        updateCollections { list ->
            list.filterNot { it.id == collection.id } +
                collection.copy(updatedAt = System.currentTimeMillis())
        }
    }

    /** 删合集不动已经收录的点：它们是复制出来的独立 Spot，不依赖合集存在。 */
    fun removeCollection(id: String) {
        updateCollections { list -> list.filterNot { it.id == id } }
    }

    /** 单条收录：把合集模板复制成我的点位，返回可展示的结果。 */
    fun collect(collectionId: String, itemId: String): CollectOutcome {
        val collection = _collections.value.firstOrNull { it.id == collectionId }
            ?: return CollectOutcome.ItemNotFound
        val outcome = CollectionLogic.collect(collection, itemId, _spots.value, maxSpots = MAX_SPOTS)
        if (outcome is CollectOutcome.Collected) upsert(outcome.spot)
        return outcome
    }

    /** 批量收录全部待规划点，只写一次盘。 */
    fun collectAll(collectionId: String): CollectSummary {
        val collection = _collections.value.firstOrNull { it.id == collectionId }
            ?: return CollectSummary()
        val (next, summary) = CollectionLogic.collectAll(collection, _spots.value, maxSpots = MAX_SPOTS)
        if (summary.added > 0) update { next }
        return summary
    }

    /** 取消收录：按「原 id + 来源合集」精确匹配，不会误删同 id 的手动点位。 */
    fun uncollect(collectionId: String, itemId: String) {
        val exists = _spots.value.any { it.id == itemId && it.sourceCollectionId == collectionId }
        if (!exists) return
        update { list -> list.filterNot { it.id == itemId && it.sourceCollectionId == collectionId } }
        runCatching { photosDir(itemId).deleteRecursively() }
    }

    // ---- 参考图 --------------------------------------------------------------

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

    // ---- 持久化 --------------------------------------------------------------

    private fun update(transform: (List<Spot>) -> List<Spot>) {
        val next = transform(_spots.value)
        _spots.value = next
        prefs.edit().putString(KEY_SPOTS, encodeSpots(next)).apply()
    }

    private fun updateCollections(transform: (List<PlaceCollection>) -> List<PlaceCollection>) {
        val next = transform(_collections.value)
        _collections.value = next
        prefs.edit().putString(KEY_COLLECTIONS, encodeCollections(next)).apply()
    }

    private fun encodeSpots(list: List<Spot>): String =
        JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

    private fun encodeCollections(list: List<PlaceCollection>): String =
        JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

    private fun loadSpots(): List<Spot> = runCatching {
        val raw = prefs.getString(KEY_SPOTS, null) ?: return emptyList()
        val array = JSONArray(raw)
        (0 until array.length()).map { Spot.fromJson(array.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun loadCollections(): List<PlaceCollection> {
        // key 不存在 = 首次启动，写入内置精选包；空数组是用户删光合集后的合法状态，不能重置。
        if (!prefs.contains(KEY_COLLECTIONS)) {
            val seed = CollectionCatalog.seed()
            prefs.edit().putString(KEY_COLLECTIONS, encodeCollections(seed)).apply()
            return seed
        }
        return runCatching {
            val raw = prefs.getString(KEY_COLLECTIONS, null) ?: return emptyList()
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                runCatching { PlaceCollection.fromJson(array.getJSONObject(i)) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val KEY_SPOTS = "spots"
        private const val KEY_COLLECTIONS = "collections"
        private const val KEY_STUDIO_STARS = "studio_stars"
        private const val STUDIO_ASSET = "places/studios.json"
        private const val MAX_EDGE_PX = 1600
        private const val MAX_SPOTS = 2000
    }
}
