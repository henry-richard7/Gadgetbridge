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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class SavedWatchFacePreset(
    val id: String,
    val name: String,
    val updatedAtMs: Long,
    val hasPhoto: Boolean,
)

/**
 * Local JSON + PNG persistence for user-created MoYoung watch face designer presets.
 */
object MoyoungWatchFacePresetStore {
    private const val PRESET_DIR = "moyoung_designer_presets"
    private const val META_NAME = "meta_name"
    private const val META_UPDATED_AT = "meta_updated_at"
    private const val META_HAS_PHOTO = "meta_has_photo"

    fun listPresets(context: Context): List<SavedWatchFacePreset> {
        val dir = presetDir(context)
        if (!dir.exists()) return emptyList()
        val files = dir.listFiles { file -> file.isFile && file.name.endsWith(".json") } ?: return emptyList()
        return files.mapNotNull { file ->
            runCatching {
                val json = JSONObject(file.readText())
                val id = file.name.removeSuffix(".json")
                val name = json.optString(META_NAME).ifBlank { id }
                val updatedAt = json.optLong(META_UPDATED_AT, file.lastModified())
                val hasPhoto = json.optBoolean(META_HAS_PHOTO, false) && photoFile(dir, id).exists()
                SavedWatchFacePreset(id = id, name = name, updatedAtMs = updatedAt, hasPhoto = hasPhoto)
            }.getOrNull()
        }.sortedByDescending { it.updatedAtMs }
    }

    fun savePreset(
        context: Context,
        name: String,
        design: MoyoungWatchFaceDesign,
        existingId: String? = null,
    ): SavedWatchFacePreset {
        val dir = presetDir(context)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val id = existingId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val cleanName = name.trim().ifEmpty { "Custom Face" }

        val photoOut = photoFile(dir, id)
        val photo = design.photoBitmap
        val hasPhoto = if (photo != null && !photo.isRecycled) {
            FileOutputStream(photoOut).use { stream ->
                photo.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            true
        } else {
            if (photoOut.exists()) {
                photoOut.delete()
            }
            false
        }

        val json = designToJson(design).apply {
            put(META_NAME, cleanName)
            put(META_UPDATED_AT, now)
            put(META_HAS_PHOTO, hasPhoto)
        }
        jsonFile(dir, id).writeText(json.toString())

        return SavedWatchFacePreset(
            id = id,
            name = cleanName,
            updatedAtMs = now,
            hasPhoto = hasPhoto,
        )
    }

    fun loadPreset(
        context: Context,
        id: String,
        watchWidth: Int,
        watchHeight: Int,
        previewWidth: Int,
        previewHeight: Int,
    ): MoyoungWatchFaceDesign? {
        val dir = presetDir(context)
        val file = jsonFile(dir, id)
        if (!file.exists()) return null
        return runCatching {
            val json = JSONObject(file.readText())
            val photoPath = photoFile(dir, id)
            val photo = if (photoPath.exists()) {
                BitmapFactory.decodeFile(photoPath.absolutePath)
            } else {
                null
            }
            designFromJson(json, watchWidth, watchHeight, previewWidth, previewHeight, photo)
        }.getOrNull()
    }

    fun deletePreset(context: Context, id: String) {
        val dir = presetDir(context)
        jsonFile(dir, id).delete()
        photoFile(dir, id).delete()
    }

    fun designToJson(design: MoyoungWatchFaceDesign): JSONObject {
        val widgetsObj = JSONObject()
        for ((id, placement) in design.widgets) {
            widgetsObj.put(
                id.name,
                JSONObject().apply {
                    put("enabled", placement.enabled)
                    put("x", placement.x)
                    put("y", placement.y)
                    put("scale", placement.scale.name)
                    if (placement.colorOverride != null) {
                        put("colorOverride", placement.colorOverride)
                    }
                },
            )
        }
        return JSONObject().apply {
            put("preset", design.preset.name)
            put("clockLayout", design.clockLayout.name)
            put("fontStyle", design.fontStyle.name)
            put("timeSize", design.timeSize.name)
            put("is24Hour", design.is24Hour)
            put("dateFormat", design.dateFormat.name)
            put("distanceUnit", design.distanceUnit.name)
            put("backgroundColor", design.backgroundColor)
            put("secondaryBgColor", design.secondaryBgColor)
            put("gradientDirection", design.gradientDirection.name)
            put("timeColor", design.timeColor)
            put("accentColor", design.accentColor)
            put("statsColor", design.statsColor)
            put("dimOverlayPercent", design.dimOverlayPercent)
            put("vignettePercent", design.vignettePercent)
            put("photoFilter", design.photoFilter.name)
            put("showCardScrim", design.showCardScrim)
            put("cardStyle", design.cardStyle.name)
            put("cardOpacityPercent", design.cardOpacityPercent)
            put("customLabel", design.customLabel)
            put("photoZoom", design.photoZoom.toDouble())
            put("photoPanX", design.photoPanX.toDouble())
            put("photoPanY", design.photoPanY.toDouble())
            put("widgets", widgetsObj)
        }
    }

    fun designFromJson(
        json: JSONObject,
        watchWidth: Int,
        watchHeight: Int,
        previewWidth: Int,
        previewHeight: Int,
        photoBitmap: Bitmap? = null,
    ): MoyoungWatchFaceDesign {
        val preset = enumOrDefault(json.optString("preset"), DesignPreset.SPORTY_HUD)
        val clockLayout = enumOrDefault(json.optString("clockLayout"), ClockLayout.INLINE)
        val fontStyle = enumOrDefault(json.optString("fontStyle"), ClockFontStyle.SEVEN_SEGMENT)
        val timeSize = enumOrDefault(json.optString("timeSize"), TimeSize.LARGE)
        val is24Hour = json.optBoolean("is24Hour", false)
        val dateFormat = enumOrDefault(json.optString("dateFormat"), DateFormatStyle.MM_DD)
        val distanceUnit = enumOrDefault(json.optString("distanceUnit"), DistanceUnit.KM)
        val gradientDirection = enumOrDefault(json.optString("gradientDirection"), GradientDirection.VERTICAL)
        val photoFilter = enumOrDefault(json.optString("photoFilter"), PhotoFilter.NONE)
        val showCardScrim = json.optBoolean("showCardScrim", true)
        val cardStyle = enumOrDefault(
            json.optString("cardStyle"),
            if (showCardScrim) CardStyle.GLASS_FILL else CardStyle.NONE,
        )

        val defaultWidgets = MoyoungWatchFaceDesign.defaultWidgets(
            preset = preset,
            watchWidth = watchWidth,
            watchHeight = watchHeight,
            timeSize = timeSize,
            is24Hour = is24Hour,
            clockLayout = clockLayout,
        )
        val widgetsJson = json.optJSONObject("widgets")
        val widgets = LinkedHashMap<WidgetId, WidgetPlacement>(WidgetId.entries.size)
        for (id in WidgetId.entries) {
            val def = defaultWidgets[id] ?: WidgetPlacement(false, 16, 16)
            val wObj = widgetsJson?.optJSONObject(id.name)
            widgets[id] = if (wObj != null) {
                WidgetPlacement(
                    enabled = wObj.optBoolean("enabled", def.enabled),
                    x = wObj.optInt("x", def.x),
                    y = wObj.optInt("y", def.y),
                    scale = enumOrDefault(wObj.optString("scale"), WidgetScale.NORMAL),
                    colorOverride = if (wObj.has("colorOverride")) wObj.optInt("colorOverride") else null,
                )
            } else {
                def
            }
        }

        return MoyoungWatchFaceDesign(
            watchWidth = watchWidth,
            watchHeight = watchHeight,
            previewWidth = previewWidth,
            previewHeight = previewHeight,
            preset = preset,
            clockLayout = clockLayout,
            fontStyle = fontStyle,
            timeSize = timeSize,
            is24Hour = is24Hour,
            dateFormat = dateFormat,
            distanceUnit = distanceUnit,
            backgroundColor = json.optInt("backgroundColor", MoyoungWatchFaceDesign.DEFAULT_BG_DARK),
            secondaryBgColor = json.optInt("secondaryBgColor", MoyoungWatchFaceDesign.DEFAULT_BG_GRADIENT_END),
            gradientDirection = gradientDirection,
            timeColor = json.optInt("timeColor", MoyoungWatchFaceDesign.DEFAULT_WHITE),
            accentColor = json.optInt("accentColor", MoyoungWatchFaceDesign.DEFAULT_CYAN),
            statsColor = json.optInt("statsColor", MoyoungWatchFaceDesign.DEFAULT_ORANGE),
            dimOverlayPercent = json.optInt("dimOverlayPercent", 30),
            vignettePercent = json.optInt("vignettePercent", 0),
            photoFilter = photoFilter,
            showCardScrim = cardStyle != CardStyle.NONE,
            cardStyle = cardStyle,
            cardOpacityPercent = json.optInt("cardOpacityPercent", 90),
            customLabel = json.optString("customLabel", ""),
            photoBitmap = photoBitmap,
            photoZoom = json.optDouble("photoZoom", 1.0).toFloat(),
            photoPanX = json.optDouble("photoPanX", 0.0).toFloat(),
            photoPanY = json.optDouble("photoPanY", 0.0).toFloat(),
            widgets = widgets,
        ).clamped()
    }

    private fun presetDir(context: Context): File = File(context.filesDir, PRESET_DIR)
    private fun jsonFile(dir: File, id: String): File = File(dir, "$id.json")
    private fun photoFile(dir: File, id: String): File = File(dir, "${id}_photo.png")

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String, default: T): T {
        if (name.isBlank()) return default
        return enumValues<T>().firstOrNull { it.name == name } ?: default
    }
}
