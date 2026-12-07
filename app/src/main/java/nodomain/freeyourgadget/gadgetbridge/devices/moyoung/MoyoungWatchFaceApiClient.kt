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
import android.net.Uri
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.util.InternetUtils
import org.json.JSONArray
import org.json.JSONObject
import org.slf4j.LoggerFactory
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

data class MoyoungWatchFaceItem(
    val id: Long,
    val name: String,
    val previewUrl: String?,
    val fileUrl: String?,
    val sizeBytes: Long,
    val downloads: Int,
    val uploader: String?,
    val tpls: List<Int>,
)

data class MoyoungWatchFaceTag(
    val id: Int,
    val name: String,
    val isPremium: Boolean,
    val faces: List<MoyoungWatchFaceItem>,
)

data class MoyoungTagListResult(
    val tags: List<MoyoungWatchFaceTag>,
)

data class MoyoungFaceListResult(
    val faces: List<MoyoungWatchFaceItem>,
    val total: Int,
)

sealed class MoyoungStoreResult<out T> {
    data class Success<T>(val data: T) : MoyoungStoreResult<T>()
    data class Error(
        val message: String,
        val isInternetAccessIssue: Boolean = false,
    ) : MoyoungStoreResult<Nothing>()
}

class MoyoungStoreApiException(message: String) : Exception(message)

/**
 * Client and JSON/URI helpers for the MoYoung / Da Fit online watch face store
 * (`https://api.moyoung.com/faces/v4/...`), routing all network traffic through [InternetUtils].
 */
object MoyoungWatchFaceApiClient {
    private val LOG = LoggerFactory.getLogger(MoyoungWatchFaceApiClient::class.java)
    const val BASE_URL = "https://api.moyoung.com"
    const val DEFAULT_PER_PAGE = 20
    private const val DOWNLOAD_MAX_ATTEMPTS = 3

    fun resolveLanguageCode(locale: Locale = GBApplication.getLanguage()): String {
        return when (val code = locale.language.lowercase(Locale.ROOT)) {
            "in" -> "id"
            "iw" -> "he"
            "" -> "en"
            else -> code
        }
    }

    fun buildTagListUri(
        tpls: String,
        fv: String,
        maxSizeBytes: Long,
        lang: String,
        page: Int = 1,
        perPage: Int = DEFAULT_PER_PAGE,
    ): Uri {
        return "$BASE_URL/faces/v4/tag-list".toUri().buildUpon()
            .appendQueryParameter("lang", lang)
            .appendQueryParameter("tpls", tpls)
            .appendQueryParameter("fv", fv)
            .appendQueryParameter("p", page.toString())
            .appendQueryParameter("per_page", perPage.toString())
            .appendQueryParameter("max_size", maxSizeBytes.toString())
            .appendQueryParameter("tested", "yes")
            .build()
    }

    fun buildListUri(
        tagId: Int,
        tpls: String,
        fv: String,
        maxSizeBytes: Long,
        lang: String,
        page: Int,
        perPage: Int = DEFAULT_PER_PAGE,
    ): Uri {
        return "$BASE_URL/faces/v4/list".toUri().buildUpon()
            .appendQueryParameter("lang", lang)
            .appendQueryParameter("tpls", tpls)
            .appendQueryParameter("fv", fv)
            .appendQueryParameter("p", page.toString())
            .appendQueryParameter("per_page", perPage.toString())
            .appendQueryParameter("max_size", maxSizeBytes.toString())
            .appendQueryParameter("tested", "yes")
            .appendQueryParameter("tag_id", tagId.toString())
            .build()
    }

    fun buildFaceDetailUri(
        faceId: Long,
        fv: String,
        maxSizeBytes: Long,
        lang: String,
    ): Uri {
        return "$BASE_URL/faces/v4/face-detail".toUri().buildUpon()
            .appendQueryParameter("id", faceId.toString())
            .appendQueryParameter("tpls", "")
            .appendQueryParameter("lang", lang)
            .appendQueryParameter("fv", fv)
            .appendQueryParameter("max_size", maxSizeBytes.toString())
            .appendQueryParameter("tested", "yes")
            .build()
    }

    @Throws(MoyoungStoreApiException::class)
    fun parseTagListResponse(json: JSONObject): MoyoungTagListResult {
        ensureOkCode(json)
        val dataArray = json.optJSONArray("data") ?: JSONArray()
        val tags = ArrayList<MoyoungWatchFaceTag>(dataArray.length())
        for (i in 0 until dataArray.length()) {
            val tagObj = dataArray.optJSONObject(i) ?: continue
            val tagId = tagObj.optInt("id", -1)
            if (tagId < 0) continue
            val tagName = tagObj.optNonBlankString("tag_name") ?: "#$tagId"
            val isPremium = tagObj.optBoolean("is_premium", false)
            val faces = parseFaceArray(tagObj.optJSONArray("faces"))
            tags.add(MoyoungWatchFaceTag(tagId, tagName, isPremium, faces))
        }
        return MoyoungTagListResult(tags)
    }

    @Throws(MoyoungStoreApiException::class)
    fun parseListResponse(json: JSONObject): MoyoungFaceListResult {
        ensureOkCode(json)
        val faces = parseFaceArray(json.optJSONArray("data"))
        val total = json.optInt("total", faces.size)
        return MoyoungFaceListResult(faces, total)
    }

    @Throws(MoyoungStoreApiException::class)
    fun parseFaceDetailFileUrl(json: JSONObject): String? {
        if (json.has("code")) {
            ensureOkCode(json)
        }
        val dataObj: JSONObject? = when {
            json.optJSONObject("data") != null -> json.optJSONObject("data")
            json.optJSONArray("data") != null -> json.optJSONArray("data")?.optJSONObject(0)
            else -> json
        }
        return dataObj?.optNonBlankString("file")
    }

    private fun ensureOkCode(json: JSONObject) {
        val code = json.optInt("code", -1)
        if (code != 0) {
            val message = json.optNonBlankString("message") ?: "API error ($code)"
            throw MoyoungStoreApiException(message)
        }
    }

    private fun parseFaceArray(array: JSONArray?): List<MoyoungWatchFaceItem> {
        if (array == null) return emptyList()
        val items = ArrayList<MoyoungWatchFaceItem>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optLong("id", -1L)
            if (id <= 0L) continue
            val name = obj.optNonBlankString("name") ?: "#$id"
            val preview = obj.optNonBlankString("preview")
            val file = obj.optNonBlankString("file")
            val size = obj.optLong("size", 0L)
            val downloads = obj.optInt("download", 0)
            val uploader = obj.optNonBlankString("uploader")
            val tplsArray = obj.optJSONArray("tpls")
            val tpls = ArrayList<Int>()
            if (tplsArray != null) {
                for (j in 0 until tplsArray.length()) {
                    val tpl = tplsArray.optInt(j, -1)
                    if (tpl >= 0) tpls.add(tpl)
                }
            } else if (obj.has("tpl") && !obj.isNull("tpl")) {
                val tpl = obj.optInt("tpl", -1)
                if (tpl >= 0) tpls.add(tpl)
            }
            items.add(
                MoyoungWatchFaceItem(
                    id = id,
                    name = name,
                    previewUrl = preview,
                    fileUrl = file,
                    sizeBytes = size,
                    downloads = downloads,
                    uploader = uploader,
                    tpls = tpls,
                ),
            )
        }
        return items
    }

    suspend fun fetchTagList(
        context: Context,
        tpls: String,
        fv: String,
        maxSizeBytes: Long,
        lang: String = resolveLanguageCode(),
        page: Int = 1,
        perPage: Int = DEFAULT_PER_PAGE,
    ): MoyoungStoreResult<MoyoungTagListResult> = withContext(Dispatchers.IO) {
        val uri = buildTagListUri(tpls, fv, maxSizeBytes, lang, page, perPage)
        getJson(context, uri, lang) { parseTagListResponse(it) }
    }

    suspend fun fetchTagFacesPage(
        context: Context,
        tagId: Int,
        tpls: String,
        fv: String,
        maxSizeBytes: Long,
        lang: String = resolveLanguageCode(),
        page: Int,
        perPage: Int = DEFAULT_PER_PAGE,
    ): MoyoungStoreResult<MoyoungFaceListResult> = withContext(Dispatchers.IO) {
        val uri = buildListUri(tagId, tpls, fv, maxSizeBytes, lang, page, perPage)
        getJson(context, uri, lang) { parseListResponse(it) }
    }

    suspend fun fetchFaceDownloadUrl(
        context: Context,
        faceId: Long,
        fv: String,
        maxSizeBytes: Long,
        lang: String = resolveLanguageCode(),
    ): MoyoungStoreResult<String> = withContext(Dispatchers.IO) {
        val uri = buildFaceDetailUri(faceId, fv, maxSizeBytes, lang)
        getJson(context, uri, lang) { json ->
            parseFaceDetailFileUrl(json)
                ?: throw MoyoungStoreApiException(
                    context.getString(R.string.moyoung_watch_face_store_no_file_url)
                )
        }
    }

    suspend fun downloadWatchFaceBin(
        context: Context,
        fileUrl: String,
        targetFile: File,
    ): MoyoungStoreResult<File> = withContext(Dispatchers.IO) {
        val uri = fileUrl.toUri()
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme !in setOf("http", "https")) {
            return@withContext MoyoungStoreResult.Error(
                context.getString(R.string.toast_error_unexpected_response)
            )
        }

        val parentDir = targetFile.parentFile
        if (parentDir != null && !parentDir.exists()) {
            parentDir.mkdirs()
        }
        val partFile = File(parentDir, "${targetFile.name}.part")

        var lastError: String? = null
        var isInternetIssue = false

        for (attempt in 1..DOWNLOAD_MAX_ATTEMPTS) {
            val (statusCode, bytes, errorReason) = InternetUtils.doBinaryGet(uri)

            if (statusCode != null && statusCode in 200..299 && bytes != null && bytes.isNotEmpty()) {
                try {
                    FileOutputStream(partFile).use { out ->
                        out.write(bytes)
                    }
                    if (targetFile.exists() && !targetFile.delete()) {
                        LOG.warn("Could not delete existing target file {}", targetFile)
                    }
                    if (!partFile.renameTo(targetFile)) {
                        partFile.copyTo(targetFile, overwrite = true)
                        partFile.delete()
                    }
                    return@withContext MoyoungStoreResult.Success(targetFile)
                } catch (e: Exception) {
                    LOG.error("Failed to write downloaded watch face to {}", targetFile, e)
                    partFile.delete()
                    return@withContext MoyoungStoreResult.Error(
                        e.localizedMessage
                            ?: context.getString(R.string.moyoung_watch_face_store_download_failed)
                    )
                }
            }

            isInternetIssue = !GBApplication.hasInternetAccess()
            lastError = when {
                errorReason != null -> errorReason
                statusCode != null -> "HTTP $statusCode"
                else -> context.getString(R.string.moyoung_watch_face_store_download_failed)
            }
            if (isInternetIssue || (statusCode != null && statusCode in 400..499)) {
                break
            }
            if (attempt < DOWNLOAD_MAX_ATTEMPTS) {
                delay(500.milliseconds)
            }
        }

        partFile.delete()
        MoyoungStoreResult.Error(
            lastError ?: context.getString(R.string.moyoung_watch_face_store_download_failed),
            isInternetAccessIssue = isInternetIssue,
        )
    }

    private inline fun <T> getJson(
        context: Context,
        uri: Uri,
        lang: String,
        parser: (JSONObject) -> T,
    ): MoyoungStoreResult<T> {
        var networkError: String? = null
        val headers = mapOf("Accept-Language" to lang)
        val response = InternetUtils.doStringRequestWithStatus(
            uri = uri,
            method = "GET",
            requestHeaders = headers,
        ) { networkError = it }
        val statusCode = response.statusCode
        val body = response.body
        if (statusCode == null || body == null) {
            return MoyoungStoreResult.Error(
                message = networkError ?: InternetUtils.networkFailureReason(null),
                isInternetAccessIssue = !GBApplication.hasInternetAccess(),
            )
        }
        if (statusCode !in 200..299) {
            LOG.warn("MoYoung store request {} returned HTTP {}", uri, statusCode)
            return MoyoungStoreResult.Error("HTTP $statusCode")
        }
        return try {
            MoyoungStoreResult.Success(parser(JSONObject(body)))
        } catch (e: MoyoungStoreApiException) {
            LOG.warn("MoYoung store API error for {}: {}", uri, e.message)
            MoyoungStoreResult.Error(
                e.message ?: context.getString(R.string.toast_error_unexpected_response)
            )
        } catch (e: Exception) {
            LOG.error("Error parsing MoYoung store JSON from {}", uri, e)
            MoyoungStoreResult.Error(
                context.getString(R.string.toast_error_unexpected_response)
            )
        }
    }

    private fun JSONObject.optNonBlankString(key: String): String? {
        if (isNull(key)) return null
        val value = optString(key, "")
        return value.takeIf { it.isNotBlank() }
    }
}
