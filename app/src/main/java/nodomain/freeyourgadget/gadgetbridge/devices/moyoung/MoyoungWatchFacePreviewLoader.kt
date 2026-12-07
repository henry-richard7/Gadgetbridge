/*  Copyright (C) 2026 Gadgetbridge contributors

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.devices.moyoung

import android.content.Context
import androidx.core.net.toUri
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.request.Options
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import nodomain.freeyourgadget.gadgetbridge.util.InternetUtils
import okio.Buffer
import okio.Path.Companion.toOkioPath
import org.slf4j.LoggerFactory
import java.io.File
import java.io.IOException

data class MoyoungPreviewImage(val url: String)

/**
 * Shared Coil [ImageLoader] for MoYoung watch face previews.
 * Fetches images through [InternetUtils] so both direct-internet builds and Internet Helper
 * builds work without adding the `INTERNET` permission to mainline.
 */
object MoyoungWatchFacePreviewLoader {
    private val LOG = LoggerFactory.getLogger(MoyoungWatchFacePreviewLoader::class.java)
    private const val PREVIEW_CACHE_DIR = "moyoung_face_previews"
    private const val DISK_CACHE_SIZE = 50L * 1024 * 1024
    private const val MAX_PARALLEL_FETCHES = 4

    private val lock = Any()
    private var imageLoader: ImageLoader? = null

    fun get(context: Context): ImageLoader {
        synchronized(lock) {
            return imageLoader ?: build(context.applicationContext).also { imageLoader = it }
        }
    }

    private fun build(appContext: Context): ImageLoader {
        val cacheDir = File(appContext.cacheDir, PREVIEW_CACHE_DIR)
        return ImageLoader.Builder(appContext)
            .components {
                add(PreviewKeyer())
                add(PreviewFetcher.Factory(Dispatchers.IO.limitedParallelism(MAX_PARALLEL_FETCHES)))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(appContext, 0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.toOkioPath())
                    .maxSizeBytes(DISK_CACHE_SIZE)
                    .build()
            }
            .build()
    }

    private class PreviewKeyer : Keyer<MoyoungPreviewImage> {
        override fun key(data: MoyoungPreviewImage, options: Options): String = data.url
    }

    private class PreviewFetcher(
        private val data: MoyoungPreviewImage,
        private val options: Options,
        private val diskCache: DiskCache?,
        private val dispatcher: CoroutineDispatcher,
    ) : Fetcher {
        class Factory(
            private val dispatcher: CoroutineDispatcher,
        ) : Fetcher.Factory<MoyoungPreviewImage> {
            override fun create(
                data: MoyoungPreviewImage,
                options: Options,
                imageLoader: ImageLoader,
            ): Fetcher {
                return PreviewFetcher(data, options, imageLoader.diskCache, dispatcher)
            }
        }

        override suspend fun fetch(): FetchResult {
            val key = data.url
            val cache = diskCache
            if ((cache != null) && options.diskCachePolicy.readEnabled) {
                cache.openSnapshot(key)?.let { snapshot ->
                    return SourceFetchResult(
                        ImageSource(snapshot.data, cache.fileSystem, key, snapshot),
                        null,
                        DataSource.DISK,
                    )
                }
            }

            val bytes = runInterruptible(dispatcher) {
                val (status, payload, errorReason) = InternetUtils.doBinaryGet(data.url.toUri())
                if (status == null || status !in 200..299 || payload == null || payload.isEmpty()) {
                    throw IOException(errorReason ?: "HTTP $status")
                }
                payload
            }

            if (cache != null && options.diskCachePolicy.writeEnabled) {
                val editor = cache.openEditor(key)
                if (editor != null) {
                    val snapshot = try {
                        cache.fileSystem.write(editor.data) {
                            write(bytes)
                        }
                        editor.commitAndOpenSnapshot()
                    } catch (e: Exception) {
                        try {
                            editor.abort()
                        } catch (abortError: Exception) {
                            LOG.warn("Failed to abort preview cache edit for {}", key, abortError)
                        }
                        throw e
                    }
                    snapshot?.let {
                        return SourceFetchResult(
                            ImageSource(it.data, cache.fileSystem, key, it),
                            null,
                            DataSource.NETWORK,
                        )
                    }
                }
            }

            return SourceFetchResult(
                ImageSource(Buffer().write(bytes), options.fileSystem),
                null,
                DataSource.NETWORK,
            )
        }
    }
}
