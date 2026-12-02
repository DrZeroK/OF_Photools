package com.zerok.lighthub.map

import android.content.Context
import com.amap.api.maps.MapsInitializer
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.time.Instant
import java.util.UUID

internal object MapCache {
    // shortcut: 目录名按高德 SDK 10.1，升级地图 SDK 时重新核对。
    private val tileFolders = listOf("mapcache", "online")
    private var openMaps = 0

    @Synchronized
    fun openMap(context: Context) {
        MapsInitializer.sdcardDir = File(storageRoot(context), "amap").absolutePath
        openMaps++
    }

    @Synchronized
    fun closeMap() {
        openMaps--
    }

    fun bytes(context: Context): Long = bytes(storageRoot(context))

    fun bytes(root: File): Long = tileDirectories(root).sumOf { folder ->
        Files.walk(folder.toPath()).use { paths ->
            paths.filter { Files.isRegularFile(it, NOFOLLOW_LINKS) }.mapToLong(Files::size).sum()
        }
    }

    fun clear(context: Context): Boolean = clear(storageRoot(context))

    @Synchronized
    fun clear(root: File): Boolean {
        check(openMaps == 0)
        val tiles = tileDirectories(root)
        if (tiles.isEmpty()) return false

        val archiveRoot = checkedChild(root, "amap-cache-archive")
        check(archiveRoot.isDirectory || archiveRoot.mkdir())
        val archivedAt = Instant.now()
        val archive = File(archiveRoot, "${archivedAt.toEpochMilli()}-${UUID.randomUUID()}")
        check(archive.mkdir())
        File(archive, "source.txt").writeText(
            tiles.joinToString("\n", prefix = "$archivedAt\n", postfix = "\n") { it.absolutePath },
        )
        for (tileDir in tiles) {
            Files.move(tileDir.toPath(), File(archive, tileDir.name).toPath(), ATOMIC_MOVE)
        }
        return true
    }

    private fun storageRoot(context: Context): File =
        (context.getExternalFilesDir(null)?.takeIf { it.isDirectory && it.canWrite() } ?: context.filesDir)
            .canonicalFile

    private fun tileDirectories(root: File): List<File> {
        val data = checkedChild(checkedChild(root, "amap"), "data_v6")
        return tileFolders.map { checkedChild(data, it) }.filter(File::isDirectory)
    }

    private fun checkedChild(parent: File, name: String): File =
        File(parent, name).also { check(it.canonicalFile == it) }
}
