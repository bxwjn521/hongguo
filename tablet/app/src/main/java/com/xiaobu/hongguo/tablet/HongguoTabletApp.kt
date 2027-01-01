package com.xiaobu.hongguo.tablet

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import java.io.File

class HongguoTabletApp : Application(), ImageLoaderFactory {
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "image_cache"))
                    .maxSizeBytes(IMAGE_CACHE_MAX_BYTES)
                    .build()
            }
            .build()

    override fun onCreate() {
        super.onCreate()
        pruneImageCacheIfNeeded()
        Thread {
            runCatching { AppUpdateManager.cleanupUpdateApks(this) }
            runCatching { SeekPreviewLoader.pruneCache(this) }
        }.start()
    }
    private fun pruneImageCacheIfNeeded() {
        val dir = File(cacheDir, "image_cache")
        val files = dir.listFiles() ?: return
        var total = 0L
        for (file in files) {
            if (file.isFile) total += file.length()
        }
        if (total > IMAGE_CACHE_MAX_BYTES) {
            files.forEach { runCatching { it.deleteRecursively() } }
        }
    }

    companion object {
        private const val IMAGE_CACHE_MAX_BYTES = 100L * 1024 * 1024
    }
}
