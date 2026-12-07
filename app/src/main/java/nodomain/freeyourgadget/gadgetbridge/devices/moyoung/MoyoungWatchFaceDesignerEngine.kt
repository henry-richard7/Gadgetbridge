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

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class DesignPreset {
    SPORTY_HUD,
    PHOTO_MINIMAL,
    CLASSIC_STACKED,
}

enum class ClockLayout {
    INLINE,
    STACKED,
}

enum class ClockFontStyle {
    SEVEN_SEGMENT,
    BOLD_SANS,
    MODERN_MONO,
    OUTLINE,
}

enum class TimeSize {
    SMALL,
    MEDIUM,
    LARGE,
}

enum class DateFormatStyle {
    MM_DD,
    DD_MM,
    MMM_DD,
    DD_MM_YY,
}

enum class DistanceUnit {
    KM,
    MI,
}

enum class GradientDirection {
    SOLID,
    VERTICAL,
    DIAGONAL,
    RADIAL,
}

enum class PhotoFilter {
    NONE,
    BW,
    SEPIA,
    VIVID,
    SOFT_BLUR,
}

enum class CardStyle {
    NONE,
    GLASS_FILL,
    OUTLINE,
    PILL,
}

enum class WidgetScale(val factor: Float) {
    SMALL(0.85f),
    NORMAL(1.0f),
    LARGE(1.2f),
}

enum class WidgetId {
    TIME,
    DATE,
    DAY_NAME,
    BATTERY,
    STEPS,
    STEPS_BAR,
    HEART_RATE,
    CALORIES,
    WEATHER,
    DISTANCE,
    BT_STATUS,
    CUSTOM_LABEL,
}

data class WidgetPlacement(
    val enabled: Boolean,
    val x: Int,
    val y: Int,
    val scale: WidgetScale = WidgetScale.NORMAL,
    val colorOverride: Int? = null,
)

data class WidgetBounds(
    val id: WidgetId,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
) {
    fun contains(px: Float, py: Float, touchPadding: Float = 8f): Boolean {
        return px >= (x - touchPadding) &&
            px <= (x + width + touchPadding) &&
            py >= (y - touchPadding) &&
            py <= (y + height + touchPadding)
    }
}

data class MoyoungWatchFaceDesign(
    val watchWidth: Int = 240,
    val watchHeight: Int = 280,
    val previewWidth: Int = 140,
    val previewHeight: Int = 163,
    val preset: DesignPreset = DesignPreset.SPORTY_HUD,
    val clockLayout: ClockLayout = ClockLayout.INLINE,
    val fontStyle: ClockFontStyle = ClockFontStyle.SEVEN_SEGMENT,
    val timeSize: TimeSize = TimeSize.LARGE,
    val is24Hour: Boolean = false,
    val dateFormat: DateFormatStyle = DateFormatStyle.MM_DD,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    val backgroundColor: Int = DEFAULT_BG_DARK,
    val secondaryBgColor: Int = DEFAULT_BG_GRADIENT_END,
    val gradientDirection: GradientDirection = GradientDirection.VERTICAL,
    val timeColor: Int = DEFAULT_WHITE,
    val accentColor: Int = DEFAULT_CYAN,
    val statsColor: Int = DEFAULT_ORANGE,
    val dimOverlayPercent: Int = 30,
    val vignettePercent: Int = 0,
    val photoFilter: PhotoFilter = PhotoFilter.NONE,
    val showCardScrim: Boolean = true,
    val cardStyle: CardStyle = CardStyle.GLASS_FILL,
    val cardOpacityPercent: Int = 90,
    val customLabel: String = "",
    val photoBitmap: Bitmap? = null,
    val photoZoom: Float = 1f,
    val photoPanX: Float = 0f,
    val photoPanY: Float = 0f,
    val widgets: Map<WidgetId, WidgetPlacement> = defaultWidgets(
        preset = DesignPreset.SPORTY_HUD,
        watchWidth = 240,
        watchHeight = 280,
        timeSize = TimeSize.LARGE,
        is24Hour = false,
    ),
) {
    fun scale(): Float = watchWidth / 240f

    fun effectiveCardStyle(): CardStyle {
        return if (!showCardScrim) CardStyle.NONE else cardStyle
    }

    fun widgetScaleFactor(id: WidgetId): Float {
        if (id == WidgetId.TIME) return scale()
        return scale() * (widgets[id]?.scale?.factor ?: 1f)
    }

    fun withPreset(newPreset: DesignPreset, keepPhoto: Boolean = true): MoyoungWatchFaceDesign {
        val nextFont = when (newPreset) {
            DesignPreset.SPORTY_HUD -> ClockFontStyle.SEVEN_SEGMENT
            DesignPreset.PHOTO_MINIMAL -> ClockFontStyle.BOLD_SANS
            DesignPreset.CLASSIC_STACKED -> ClockFontStyle.MODERN_MONO
        }
        val nextTimeSize = when (newPreset) {
            DesignPreset.SPORTY_HUD -> TimeSize.MEDIUM
            DesignPreset.PHOTO_MINIMAL -> TimeSize.LARGE
            DesignPreset.CLASSIC_STACKED -> TimeSize.LARGE
        }
        val nextCardStyle = when (newPreset) {
            DesignPreset.SPORTY_HUD -> CardStyle.GLASS_FILL
            DesignPreset.PHOTO_MINIMAL -> CardStyle.NONE
            DesignPreset.CLASSIC_STACKED -> CardStyle.GLASS_FILL
        }
        val nextDim = when (newPreset) {
            DesignPreset.SPORTY_HUD -> 35
            DesignPreset.PHOTO_MINIMAL -> 30
            DesignPreset.CLASSIC_STACKED -> 35
        }
        return copy(
            preset = newPreset,
            clockLayout = ClockLayout.INLINE,
            fontStyle = nextFont,
            timeSize = nextTimeSize,
            showCardScrim = nextCardStyle != CardStyle.NONE,
            cardStyle = nextCardStyle,
            dimOverlayPercent = nextDim,
            photoBitmap = if (keepPhoto) photoBitmap else null,
            widgets = defaultWidgets(newPreset, watchWidth, watchHeight, nextTimeSize, is24Hour),
        ).clamped()
    }

    fun resetPositionsOnly(): MoyoungWatchFaceDesign {
        val defaults = defaultWidgets(preset, watchWidth, watchHeight, timeSize, is24Hour, clockLayout)
        val merged = LinkedHashMap<WidgetId, WidgetPlacement>(WidgetId.entries.size)
        for (id in WidgetId.entries) {
            val current = widgets[id]
            val def = defaults[id] ?: WidgetPlacement(false, 16, 16)
            merged[id] = if (current != null) {
                current.copy(x = def.x, y = def.y)
            } else {
                def
            }
        }
        return copy(widgets = merged).clamped()
    }

    fun clamped(): MoyoungWatchFaceDesign {
        val updated = LinkedHashMap<WidgetId, WidgetPlacement>(widgets.size)
        for ((id, placement) in widgets) {
            val (widgetW, widgetH) = widgetDimensions(id)
            val maxX = (watchWidth - widgetW).coerceAtLeast(0)
            val maxY = (watchHeight - widgetH).coerceAtLeast(0)
            updated[id] = placement.copy(
                x = placement.x.coerceIn(0, maxX),
                y = placement.y.coerceIn(0, maxY),
            )
        }
        return copy(
            dimOverlayPercent = dimOverlayPercent.coerceIn(0, 85),
            vignettePercent = vignettePercent.coerceIn(0, 80),
            cardOpacityPercent = cardOpacityPercent.coerceIn(20, 100),
            customLabel = customLabel.take(18),
            photoZoom = photoZoom.coerceIn(1f, 3f),
            photoPanX = photoPanX.coerceIn(-1f, 1f),
            photoPanY = photoPanY.coerceIn(-1f, 1f),
            widgets = updated,
        )
    }

    fun widgetDimensions(id: WidgetId): WidgetSize {
        val ws = widgetScaleFactor(id)
        return when (id) {
            WidgetId.TIME -> {
                val (dw, dh) = timeDigitDimensions()
                val gap = (3 * ws).roundToInt().coerceAtLeast(2)
                val amPmW = if (!is24Hour) (16 * ws).roundToInt().coerceAtLeast(12) + gap else 0
                if (clockLayout == ClockLayout.STACKED) {
                    val rowGap = (4 * ws).roundToInt().coerceAtLeast(2)
                    WidgetSize(
                        width = dw * 2 + gap + amPmW,
                        height = dh * 2 + rowGap,
                    )
                } else {
                    val colonW = (dw * 0.34f).roundToInt().coerceAtLeast(6)
                    WidgetSize(
                        width = dw * 4 + colonW + gap * 4 + amPmW,
                        height = dh,
                    )
                }
            }
            WidgetId.DATE -> {
                val dw = (10 * ws).roundToInt().coerceAtLeast(7)
                val dh = (18 * ws).roundToInt().coerceAtLeast(13)
                val slashW = (8 * ws).roundToInt().coerceAtLeast(5)
                when (dateFormat) {
                    DateFormatStyle.MMM_DD -> {
                        val monthW = (38 * ws).roundToInt().coerceAtLeast(28)
                        WidgetSize(width = monthW + 4 + dw * 2 + 4, height = dh)
                    }
                    DateFormatStyle.DD_MM_YY -> {
                        WidgetSize(width = dw * 6 + slashW * 2 + 12, height = dh)
                    }
                    DateFormatStyle.MM_DD, DateFormatStyle.DD_MM -> {
                        WidgetSize(width = dw * 4 + slashW + 8, height = dh)
                    }
                }
            }
            WidgetId.DAY_NAME -> WidgetSize(
                width = (46 * ws).roundToInt().coerceAtLeast(32),
                height = (20 * ws).roundToInt().coerceAtLeast(14),
            )
            WidgetId.BATTERY -> {
                val dw = (10 * ws).roundToInt().coerceAtLeast(7)
                val dh = (18 * ws).roundToInt().coerceAtLeast(13)
                val iconW = (14 * ws).roundToInt().coerceAtLeast(10)
                val pctW = (10 * ws).roundToInt().coerceAtLeast(8)
                WidgetSize(
                    width = iconW + 4 + dw * 3 + 4 + 2 + pctW,
                    height = dh,
                )
            }
            WidgetId.STEPS -> {
                val dw = (13 * ws).roundToInt().coerceAtLeast(9)
                val dh = (22 * ws).roundToInt().coerceAtLeast(15)
                val iconW = (16 * ws).roundToInt().coerceAtLeast(12)
                WidgetSize(
                    width = iconW + 4 + dw * 5 + 8,
                    height = dh,
                )
            }
            WidgetId.STEPS_BAR -> WidgetSize(
                width = (196 * ws).roundToInt().coerceIn(80, watchWidth - 8),
                height = (8 * ws).roundToInt().coerceAtLeast(5),
            )
            WidgetId.HEART_RATE -> {
                val dw = (12 * ws).roundToInt().coerceAtLeast(8)
                val dh = (20 * ws).roundToInt().coerceAtLeast(14)
                val iconW = (15 * ws).roundToInt().coerceAtLeast(11)
                WidgetSize(
                    width = iconW + 4 + dw * 3 + 4,
                    height = dh,
                )
            }
            WidgetId.CALORIES -> {
                val dw = (12 * ws).roundToInt().coerceAtLeast(8)
                val dh = (20 * ws).roundToInt().coerceAtLeast(14)
                val iconW = (14 * ws).roundToInt().coerceAtLeast(10)
                WidgetSize(
                    width = iconW + 4 + dw * 4 + 6,
                    height = dh,
                )
            }
            WidgetId.WEATHER -> {
                val dw = (11 * ws).roundToInt().coerceAtLeast(8)
                val dh = (19 * ws).roundToInt().coerceAtLeast(14)
                val iconW = (15 * ws).roundToInt().coerceAtLeast(11)
                WidgetSize(
                    width = iconW + 4 + dw * 4 + 6,
                    height = dh,
                )
            }
            WidgetId.DISTANCE -> {
                val dw = (11 * ws).roundToInt().coerceAtLeast(8)
                val dh = (19 * ws).roundToInt().coerceAtLeast(14)
                val iconW = (14 * ws).roundToInt().coerceAtLeast(10)
                val unitW = (22 * ws).roundToInt().coerceAtLeast(16)
                WidgetSize(
                    width = iconW + 4 + dw * 2 + 6 + unitW,
                    height = dh,
                )
            }
            WidgetId.BT_STATUS -> {
                val size = (20 * ws).roundToInt().coerceAtLeast(14)
                WidgetSize(width = size, height = size)
            }
            WidgetId.CUSTOM_LABEL -> {
                val label = customLabel.trim().ifEmpty { "MY WATCH" }
                val textSize = 13f * ws
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.textSize = textSize
                    this.typeface = Typeface.DEFAULT_BOLD
                }
                val textW = paint.measureText(label).roundToInt()
                val padX = (10 * ws).roundToInt().coerceAtLeast(6)
                val height = (20 * ws).roundToInt().coerceAtLeast(16)
                WidgetSize(
                    width = (textW + padX).coerceIn(36, (watchWidth - 12).coerceAtLeast(36)),
                    height = height,
                )
            }
        }
    }

    fun timeDigitDimensions(): WidgetSize {
        val s = scale()
        return when (timeSize) {
            TimeSize.SMALL -> WidgetSize(
                width = (28 * s).roundToInt().coerceAtLeast(18),
                height = (50 * s).roundToInt().coerceAtLeast(32),
            )
            TimeSize.MEDIUM -> WidgetSize(
                width = (34 * s).roundToInt().coerceAtLeast(22),
                height = (62 * s).roundToInt().coerceAtLeast(40),
            )
            TimeSize.LARGE -> WidgetSize(
                width = (40 * s).roundToInt().coerceAtLeast(26),
                height = (72 * s).roundToInt().coerceAtLeast(46),
            )
        }
    }

    fun enabledWidgetBounds(): List<WidgetBounds> {
        val out = ArrayList<WidgetBounds>()
        for (id in WidgetId.entries) {
            val placement = widgets[id] ?: continue
            if (!placement.enabled) continue
            val size = widgetDimensions(id)
            out.add(WidgetBounds(id, placement.x, placement.y, size.width, size.height))
        }
        return out
    }

    companion object {
        const val DEFAULT_BG_DARK = 0xFF090C11.toInt()
        const val DEFAULT_BG_GRADIENT_END = 0xFF141E30.toInt()
        const val DEFAULT_WHITE = 0xFFF5FAFF.toInt()
        const val DEFAULT_CYAN = 0xFF00E5FF.toInt()
        const val DEFAULT_ORANGE = 0xFFFF6B00.toInt()
        const val DEFAULT_RED = 0xFFFF3B5C.toInt()
        const val DEFAULT_GREEN = 0xFF39FF14.toInt()

        fun defaultWidgets(
            preset: DesignPreset,
            watchWidth: Int,
            watchHeight: Int,
            timeSize: TimeSize,
            is24Hour: Boolean,
            clockLayout: ClockLayout = ClockLayout.INLINE,
        ): Map<WidgetId, WidgetPlacement> {
            val s = watchWidth / 240f
            val hScale = watchHeight / 280f
            val dw = when (timeSize) {
                TimeSize.SMALL -> (28 * s).roundToInt()
                TimeSize.MEDIUM -> (34 * s).roundToInt()
                TimeSize.LARGE -> (40 * s).roundToInt()
            }
            val gap = (3 * s).roundToInt().coerceAtLeast(2)
            val amPmW = if (!is24Hour) (16 * s).roundToInt() + gap else 0
            val timeW = if (clockLayout == ClockLayout.STACKED) {
                dw * 2 + gap + amPmW
            } else {
                val colonW = (dw * 0.34f).roundToInt().coerceAtLeast(6)
                dw * 4 + colonW + gap * 4 + amPmW
            }
            val centerTimeX = ((watchWidth - timeW) / 2).coerceAtLeast(4)

            return when (preset) {
                DesignPreset.SPORTY_HUD -> linkedMapOf(
                    WidgetId.DATE to WidgetPlacement(true, (14 * s).roundToInt(), (16 * hScale).roundToInt()),
                    WidgetId.DAY_NAME to WidgetPlacement(true, (95 * s).roundToInt(), (15 * hScale).roundToInt()),
                    WidgetId.BATTERY to WidgetPlacement(true, (162 * s).roundToInt(), (16 * hScale).roundToInt()),
                    WidgetId.TIME to WidgetPlacement(true, centerTimeX, (58 * hScale).roundToInt()),
                    WidgetId.STEPS_BAR to WidgetPlacement(true, ((watchWidth - (196 * s).roundToInt()) / 2).coerceAtLeast(8), (138 * hScale).roundToInt()),
                    WidgetId.STEPS to WidgetPlacement(true, (16 * s).roundToInt(), (172 * hScale).roundToInt()),
                    WidgetId.WEATHER to WidgetPlacement(false, (152 * s).roundToInt(), (173 * hScale).roundToInt()),
                    WidgetId.HEART_RATE to WidgetPlacement(true, (16 * s).roundToInt(), (228 * hScale).roundToInt()),
                    WidgetId.CALORIES to WidgetPlacement(true, (130 * s).roundToInt(), (228 * hScale).roundToInt()),
                    WidgetId.DISTANCE to WidgetPlacement(false, (148 * s).roundToInt(), (200 * hScale).roundToInt()),
                    WidgetId.BT_STATUS to WidgetPlacement(false, (136 * s).roundToInt(), (15 * hScale).roundToInt()),
                    WidgetId.CUSTOM_LABEL to WidgetPlacement(false, (70 * s).roundToInt(), (254 * hScale).roundToInt()),
                )
                DesignPreset.PHOTO_MINIMAL -> linkedMapOf(
                    WidgetId.DATE to WidgetPlacement(true, (16 * s).roundToInt(), (16 * hScale).roundToInt()),
                    WidgetId.DAY_NAME to WidgetPlacement(true, (86 * s).roundToInt(), (15 * hScale).roundToInt()),
                    WidgetId.BATTERY to WidgetPlacement(true, (162 * s).roundToInt(), (16 * hScale).roundToInt()),
                    WidgetId.TIME to WidgetPlacement(true, centerTimeX, (168 * hScale).roundToInt()),
                    WidgetId.STEPS_BAR to WidgetPlacement(false, (22 * s).roundToInt(), (252 * hScale).roundToInt()),
                    WidgetId.STEPS to WidgetPlacement(false, (20 * s).roundToInt(), (244 * hScale).roundToInt()),
                    WidgetId.WEATHER to WidgetPlacement(false, (152 * s).roundToInt(), (140 * hScale).roundToInt()),
                    WidgetId.HEART_RATE to WidgetPlacement(false, (16 * s).roundToInt(), (244 * hScale).roundToInt()),
                    WidgetId.CALORIES to WidgetPlacement(false, (130 * s).roundToInt(), (244 * hScale).roundToInt()),
                    WidgetId.DISTANCE to WidgetPlacement(false, (148 * s).roundToInt(), (244 * hScale).roundToInt()),
                    WidgetId.BT_STATUS to WidgetPlacement(false, (136 * s).roundToInt(), (15 * hScale).roundToInt()),
                    WidgetId.CUSTOM_LABEL to WidgetPlacement(false, (70 * s).roundToInt(), (252 * hScale).roundToInt()),
                )
                DesignPreset.CLASSIC_STACKED -> linkedMapOf(
                    WidgetId.DATE to WidgetPlacement(true, (44 * s).roundToInt(), (22 * hScale).roundToInt()),
                    WidgetId.DAY_NAME to WidgetPlacement(true, (114 * s).roundToInt(), (21 * hScale).roundToInt()),
                    WidgetId.BATTERY to WidgetPlacement(true, (168 * s).roundToInt(), (22 * hScale).roundToInt()),
                    WidgetId.TIME to WidgetPlacement(true, centerTimeX, (76 * hScale).roundToInt()),
                    WidgetId.STEPS_BAR to WidgetPlacement(true, ((watchWidth - (196 * s).roundToInt()) / 2).coerceAtLeast(8), (166 * hScale).roundToInt()),
                    WidgetId.STEPS to WidgetPlacement(true, (74 * s).roundToInt(), (190 * hScale).roundToInt()),
                    WidgetId.WEATHER to WidgetPlacement(false, (152 * s).roundToInt(), (190 * hScale).roundToInt()),
                    WidgetId.HEART_RATE to WidgetPlacement(true, (22 * s).roundToInt(), (234 * hScale).roundToInt()),
                    WidgetId.CALORIES to WidgetPlacement(true, (134 * s).roundToInt(), (234 * hScale).roundToInt()),
                    WidgetId.DISTANCE to WidgetPlacement(false, (148 * s).roundToInt(), (210 * hScale).roundToInt()),
                    WidgetId.BT_STATUS to WidgetPlacement(false, (142 * s).roundToInt(), (21 * hScale).roundToInt()),
                    WidgetId.CUSTOM_LABEL to WidgetPlacement(false, (70 * s).roundToInt(), (256 * hScale).roundToInt()),
                )
            }
        }
    }
}

data class WidgetSize(
    val width: Int,
    val height: Int,
)

/**
 * High-level renderer and Type C `.bin` compiler for [MoyoungWatchFaceDesign].
 */
object MoyoungTypeCFaceRenderer {
    private val SEGMENT_MASKS = arrayOf(
        booleanArrayOf(true, true, true, true, true, true, false),   // 0
        booleanArrayOf(false, true, true, false, false, false, false), // 1
        booleanArrayOf(true, true, false, true, true, false, true),  // 2
        booleanArrayOf(true, true, true, true, false, false, true),  // 3
        booleanArrayOf(false, true, true, false, false, true, true), // 4
        booleanArrayOf(true, false, true, true, false, true, true),  // 5
        booleanArrayOf(true, false, true, true, true, true, true),   // 6
        booleanArrayOf(true, true, true, false, false, false, false),// 7
        booleanArrayOf(true, true, true, true, true, true, true),    // 8
        booleanArrayOf(true, true, true, true, false, true, true),   // 9
    )

    private val DAY_NAMES = listOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")
    private val MONTH_NAMES = listOf(
        "JAN", "FEB", "MAR", "APR", "MAY", "JUN",
        "JUL", "AUG", "SEP", "OCT", "NOV", "DEC",
    )

    fun renderBackgroundBitmap(design: MoyoungWatchFaceDesign): Bitmap {
        val w = design.watchWidth
        val h = design.watchHeight
        val bg = createBitmap(w, h)
        val canvas = Canvas(bg)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val photo = design.photoBitmap
        if (photo != null && !photo.isRecycled) {
            drawCroppedPhoto(canvas, photo, w, h, design.photoZoom, design.photoPanX, design.photoPanY)
            if (design.photoFilter != PhotoFilter.NONE) {
                applyPhotoFilterInPlace(bg, design.photoFilter)
            }
            if (design.dimOverlayPercent > 0) {
                val alpha = (design.dimOverlayPercent * 255 / 100).coerceIn(0, 230)
                canvas.drawColor(Color.argb(alpha, 0, 0, 0))
            }
        } else {
            drawBackgroundFill(canvas, design, paint)
            if (design.preset == DesignPreset.SPORTY_HUD) {
                drawSportyDecorations(canvas, design)
            }
        }

        if (design.vignettePercent > 0) {
            drawVignetteOverlay(canvas, w, h, design.vignettePercent)
        }

        if (design.effectiveCardStyle() != CardStyle.NONE) {
            drawWidgetScrims(canvas, design)
        }
        drawStaticWidgetIcons(canvas, design)
        drawCustomLabel(canvas, design)
        return bg
    }

    fun renderPreviewMockup(design: MoyoungWatchFaceDesign): Bitmap {
        val bg = renderBackgroundBitmap(design)
        val canvas = Canvas(bg)
        val noShadow = design.effectiveCardStyle() != CardStyle.NONE

        // TIME
        design.widgets[WidgetId.TIME]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.TIME)
            val timeColor = pos.colorOverride ?: design.timeColor
            val digitSize = design.timeDigitDimensions()
            val gap = (3 * ws).roundToInt().coerceAtLeast(2)
            val dimSegColor = if (!noShadow && design.fontStyle == ClockFontStyle.SEVEN_SEGMENT) {
                null
            } else if (design.fontStyle == ClockFontStyle.SEVEN_SEGMENT) {
                ColorUtils.setAlphaComponent(timeColor, 34)
            } else {
                null
            }
            val digits = (0..9).map { d ->
                renderDigitGlyph(d, digitSize.width, digitSize.height, timeColor, design.fontStyle, dimSegColor, !noShadow)
            }
            if (design.clockLayout == ClockLayout.STACKED) {
                val rowGap = (4 * ws).roundToInt().coerceAtLeast(2)
                val row2Y = pos.y + digitSize.height + rowGap
                canvas.drawBitmap(digits[1], pos.x.toFloat(), pos.y.toFloat(), null)
                canvas.drawBitmap(digits[0], (pos.x + digitSize.width + gap).toFloat(), pos.y.toFloat(), null)
                canvas.drawBitmap(digits[2], pos.x.toFloat(), row2Y.toFloat(), null)
                canvas.drawBitmap(digits[8], (pos.x + digitSize.width + gap).toFloat(), row2Y.toFloat(), null)
                if (!design.is24Hour) {
                    val amW = (16 * ws).roundToInt().coerceAtLeast(12)
                    val amH = (14 * ws).roundToInt().coerceAtLeast(10)
                    val am = renderTextGlyph("AM", amW, amH, design.statsColor, design.fontStyle, 10f * ws)
                    canvas.drawBitmap(am, (pos.x + digitSize.width * 2 + gap * 2).toFloat(), (pos.y + (4 * ws).roundToInt()).toFloat(), null)
                }
            } else {
                val colonW = (digitSize.width * 0.34f).roundToInt().coerceAtLeast(6)
                val colon = renderColonGlyph(colonW, digitSize.height, design.accentColor, design.fontStyle)
                var cursorX = pos.x
                val ty = pos.y.toFloat()
                canvas.drawBitmap(digits[1], cursorX.toFloat(), ty, null)
                cursorX += digitSize.width + gap
                canvas.drawBitmap(digits[0], cursorX.toFloat(), ty, null)
                cursorX += digitSize.width + gap
                canvas.drawBitmap(colon, cursorX.toFloat(), ty, null)
                cursorX += colonW + gap
                canvas.drawBitmap(digits[2], cursorX.toFloat(), ty, null)
                cursorX += digitSize.width + gap
                canvas.drawBitmap(digits[8], cursorX.toFloat(), ty, null)
                if (!design.is24Hour) {
                    cursorX += digitSize.width + gap
                    val amW = (16 * ws).roundToInt().coerceAtLeast(12)
                    val amH = (14 * ws).roundToInt().coerceAtLeast(10)
                    val am = renderTextGlyph("AM", amW, amH, design.statsColor, design.fontStyle, 10f * ws)
                    canvas.drawBitmap(am, cursorX.toFloat(), (pos.y + (4 * ws).roundToInt()).toFloat(), null)
                }
            }
        }

        // DATE
        design.widgets[WidgetId.DATE]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.DATE)
            val dateColor = pos.colorOverride ?: design.timeColor
            val dw = (10 * ws).roundToInt().coerceAtLeast(7)
            val dh = (18 * ws).roundToInt().coerceAtLeast(13)
            val slashW = (8 * ws).roundToInt().coerceAtLeast(5)
            val digits = (0..9).map { d ->
                renderDigitGlyph(d, dw, dh, dateColor, design.fontStyle, null, !noShadow)
            }
            val slash = renderTextGlyph("/", slashW, dh, design.accentColor, design.fontStyle, 14f * ws)
            val dy = pos.y.toFloat()
            when (design.dateFormat) {
                DateFormatStyle.MM_DD -> {
                    var cx = pos.x
                    canvas.drawBitmap(digits[1], cx.toFloat(), dy, null); cx += dw + 2
                    canvas.drawBitmap(digits[2], cx.toFloat(), dy, null); cx += dw + 2
                    canvas.drawBitmap(slash, cx.toFloat(), dy, null); cx += slashW + 2
                    canvas.drawBitmap(digits[0], cx.toFloat(), dy, null); cx += dw + 2
                    canvas.drawBitmap(digits[6], cx.toFloat(), dy, null)
                }
                DateFormatStyle.DD_MM -> {
                    var cx = pos.x
                    canvas.drawBitmap(digits[0], cx.toFloat(), dy, null); cx += dw + 2
                    canvas.drawBitmap(digits[6], cx.toFloat(), dy, null); cx += dw + 2
                    canvas.drawBitmap(slash, cx.toFloat(), dy, null); cx += slashW + 2
                    canvas.drawBitmap(digits[1], cx.toFloat(), dy, null); cx += dw + 2
                    canvas.drawBitmap(digits[2], cx.toFloat(), dy, null)
                }
                DateFormatStyle.MMM_DD -> {
                    val monthW = (38 * ws).roundToInt().coerceAtLeast(28)
                    val monthGlyph = renderTextGlyph("DEC", monthW, dh, design.accentColor, design.fontStyle, 12f * ws)
                    var cx = pos.x
                    canvas.drawBitmap(monthGlyph, cx.toFloat(), dy, null); cx += monthW + 4
                    canvas.drawBitmap(digits[0], cx.toFloat(), dy, null); cx += dw + 2
                    canvas.drawBitmap(digits[6], cx.toFloat(), dy, null)
                }
                DateFormatStyle.DD_MM_YY -> {
                    var cx = pos.x
                    canvas.drawBitmap(digits[0], cx.toFloat(), dy, null); cx += dw + 2
                    canvas.drawBitmap(digits[6], cx.toFloat(), dy, null); cx += dw + 2
                    canvas.drawBitmap(slash, cx.toFloat(), dy, null); cx += slashW + 2
                    canvas.drawBitmap(digits[1], cx.toFloat(), dy, null); cx += dw + 2
                    canvas.drawBitmap(digits[2], cx.toFloat(), dy, null); cx += dw + 2
                    canvas.drawBitmap(slash, cx.toFloat(), dy, null); cx += slashW + 2
                    canvas.drawBitmap(digits[2], cx.toFloat(), dy, null); cx += dw + 2
                    canvas.drawBitmap(digits[6], cx.toFloat(), dy, null)
                }
            }
        }

        // DAY_NAME
        design.widgets[WidgetId.DAY_NAME]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.DAY_NAME)
            val size = design.widgetDimensions(WidgetId.DAY_NAME)
            val color = pos.colorOverride ?: design.accentColor
            val badge = renderDayBadge("SUN", size.width, size.height, color, design.fontStyle, ws)
            canvas.drawBitmap(badge, pos.x.toFloat(), pos.y.toFloat(), null)
        }

        // BATTERY
        design.widgets[WidgetId.BATTERY]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.BATTERY)
            val color = pos.colorOverride ?: MoyoungWatchFaceDesign.DEFAULT_GREEN
            val dw = (10 * ws).roundToInt().coerceAtLeast(7)
            val dh = (18 * ws).roundToInt().coerceAtLeast(13)
            val iconW = (14 * ws).roundToInt().coerceAtLeast(10)
            val digits = (0..9).map { d ->
                renderDigitGlyph(d, dw, dh, color, design.fontStyle, null, false)
            }
            var cx = pos.x + iconW + 4
            canvas.drawBitmap(digits[9], cx.toFloat(), pos.y.toFloat(), null)
            cx += dw + 2
            canvas.drawBitmap(digits[5], cx.toFloat(), pos.y.toFloat(), null)
        }

        // STEPS
        design.widgets[WidgetId.STEPS]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.STEPS)
            val color = pos.colorOverride ?: design.accentColor
            val dw = (13 * ws).roundToInt().coerceAtLeast(9)
            val dh = (22 * ws).roundToInt().coerceAtLeast(15)
            val iconW = (16 * ws).roundToInt().coerceAtLeast(12)
            val digits = (0..9).map { d ->
                renderDigitGlyph(d, dw, dh, color, design.fontStyle, null, !noShadow)
            }
            var cx = pos.x + iconW + 4
            for (digit in intArrayOf(8, 4, 2, 0)) {
                canvas.drawBitmap(digits[digit], cx.toFloat(), pos.y.toFloat(), null)
                cx += dw + 2
            }
        }

        // STEPS_BAR
        design.widgets[WidgetId.STEPS_BAR]?.takeIf { it.enabled }?.let { pos ->
            val size = design.widgetDimensions(WidgetId.STEPS_BAR)
            val color = pos.colorOverride ?: design.accentColor
            val frame = renderStepsProgressFrame(7, size.width, size.height, color, design.statsColor)
            canvas.drawBitmap(frame, pos.x.toFloat(), pos.y.toFloat(), null)
        }

        // HEART_RATE
        design.widgets[WidgetId.HEART_RATE]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.HEART_RATE)
            val color = pos.colorOverride ?: design.timeColor
            val dw = (12 * ws).roundToInt().coerceAtLeast(8)
            val dh = (20 * ws).roundToInt().coerceAtLeast(14)
            val iconW = (15 * ws).roundToInt().coerceAtLeast(11)
            val digits = (0..9).map { d ->
                renderDigitGlyph(d, dw, dh, color, design.fontStyle, null, !noShadow)
            }
            var cx = pos.x + iconW + 4
            for (digit in intArrayOf(7, 2)) {
                canvas.drawBitmap(digits[digit], cx.toFloat(), pos.y.toFloat(), null)
                cx += dw + 2
            }
        }

        // CALORIES
        design.widgets[WidgetId.CALORIES]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.CALORIES)
            val color = pos.colorOverride ?: design.timeColor
            val dw = (12 * ws).roundToInt().coerceAtLeast(8)
            val dh = (20 * ws).roundToInt().coerceAtLeast(14)
            val iconW = (14 * ws).roundToInt().coerceAtLeast(10)
            val digits = (0..9).map { d ->
                renderDigitGlyph(d, dw, dh, color, design.fontStyle, null, !noShadow)
            }
            var cx = pos.x + iconW + 4
            for (digit in intArrayOf(3, 4, 8)) {
                canvas.drawBitmap(digits[digit], cx.toFloat(), pos.y.toFloat(), null)
                cx += dw + 2
            }
        }

        // WEATHER
        design.widgets[WidgetId.WEATHER]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.WEATHER)
            val color = pos.colorOverride ?: design.timeColor
            val dw = (11 * ws).roundToInt().coerceAtLeast(8)
            val dh = (19 * ws).roundToInt().coerceAtLeast(14)
            val iconW = (15 * ws).roundToInt().coerceAtLeast(11)
            val digits = (0..9).map { d ->
                renderDigitGlyph(d, dw, dh, color, design.fontStyle, null, !noShadow)
            }
            val degC = renderTextGlyph("°C", dw * 2, dh, design.accentColor, design.fontStyle, 13f * ws)
            var cx = pos.x + iconW + 4
            canvas.drawBitmap(digits[2], cx.toFloat(), pos.y.toFloat(), null); cx += dw + 2
            canvas.drawBitmap(digits[4], cx.toFloat(), pos.y.toFloat(), null); cx += dw + 2
            canvas.drawBitmap(degC, cx.toFloat(), pos.y.toFloat(), null)
        }

        // DISTANCE
        design.widgets[WidgetId.DISTANCE]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.DISTANCE)
            val color = pos.colorOverride ?: design.accentColor
            val dw = (11 * ws).roundToInt().coerceAtLeast(8)
            val dh = (19 * ws).roundToInt().coerceAtLeast(14)
            val iconW = (14 * ws).roundToInt().coerceAtLeast(10)
            val unitW = (22 * ws).roundToInt().coerceAtLeast(16)
            val digits = (0..9).map { d ->
                renderDigitGlyph(d, dw, dh, color, design.fontStyle, null, !noShadow)
            }
            val unitText = if (design.distanceUnit == DistanceUnit.MI) "mi" else "km"
            val unitGlyph = renderTextGlyph(unitText, unitW, dh, design.statsColor, design.fontStyle, 12f * ws)
            var cx = pos.x + iconW + 4
            canvas.drawBitmap(digits[0], cx.toFloat(), pos.y.toFloat(), null); cx += dw + 2
            canvas.drawBitmap(digits[5], cx.toFloat(), pos.y.toFloat(), null); cx += dw + 4
            canvas.drawBitmap(unitGlyph, cx.toFloat(), pos.y.toFloat(), null)
        }

        // BT_STATUS
        design.widgets[WidgetId.BT_STATUS]?.takeIf { it.enabled }?.let { pos ->
            val size = design.widgetDimensions(WidgetId.BT_STATUS)
            val color = pos.colorOverride ?: design.accentColor
            val btGlyph = renderBluetoothGlyph(size.width, size.height, color, connected = true)
            canvas.drawBitmap(btGlyph, pos.x.toFloat(), pos.y.toFloat(), null)
        }

        return bg
    }

    fun buildTypeCWatchFace(
        rawDesign: MoyoungWatchFaceDesign,
        faceNumber: Int = TypeCFaceBuilder.DEFAULT_FACE_NUMBER,
    ): BuiltTypeCFace {
        val design = rawDesign.clamped()
        val noShadow = design.effectiveCardStyle() != CardStyle.NONE
        val bg = renderBackgroundBitmap(design)
        val mockup = renderPreviewMockup(design)
        val preview = mockup.scale(design.previewWidth, design.previewHeight, filter = true)

        val builder = TypeCFaceBuilder(bgBitmap = bg, previewBitmap = preview, faceNumber = faceNumber)

        // DATE
        design.widgets[WidgetId.DATE]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.DATE)
            val color = pos.colorOverride ?: design.timeColor
            val dw = (10 * ws).roundToInt().coerceAtLeast(7)
            val dh = (18 * ws).roundToInt().coerceAtLeast(13)
            val slashW = (8 * ws).roundToInt().coerceAtLeast(5)
            val dateDigits = (0..9).map { d ->
                renderDigitGlyph(d, dw, dh, color, design.fontStyle, null, !noShadow)
            }
            val slash = renderTextGlyph("/", slashW, dh, design.accentColor, design.fontStyle, 14f * ws)
            val dy = pos.y

            when (design.dateFormat) {
                DateFormatStyle.MM_DD -> {
                    val monthX = pos.x
                    val slashX = monthX + dw * 2 + 4
                    val dayX = slashX + slashW + 2
                    val idxMonth = builder.addBlobSet(dateDigits, blendAtX = monthX, blendAtY = dy)
                    val idxSlash = builder.addBlobSet(listOf(slash), blendAtX = slashX, blendAtY = dy)
                    val idxDay = builder.addBlobSet(dateDigits, blendAtX = dayX, blendAtY = dy)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_MONTH_NUM, idxMonth, monthX, dy, dw, dh)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_SEPARATOR, idxSlash, slashX, dy, slashW, dh)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_DAY_NUM, idxDay, dayX, dy, dw, dh)
                }
                DateFormatStyle.DD_MM -> {
                    val dayX = pos.x
                    val slashX = dayX + dw * 2 + 4
                    val monthX = slashX + slashW + 2
                    val idxDay = builder.addBlobSet(dateDigits, blendAtX = dayX, blendAtY = dy)
                    val idxSlash = builder.addBlobSet(listOf(slash), blendAtX = slashX, blendAtY = dy)
                    val idxMonth = builder.addBlobSet(dateDigits, blendAtX = monthX, blendAtY = dy)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_DAY_NUM, idxDay, dayX, dy, dw, dh)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_SEPARATOR, idxSlash, slashX, dy, slashW, dh)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_MONTH_NUM, idxMonth, monthX, dy, dw, dh)
                }
                DateFormatStyle.MMM_DD -> {
                    val monthW = (38 * ws).roundToInt().coerceAtLeast(28)
                    val monthNames = MONTH_NAMES.map { m ->
                        renderTextGlyph(m, monthW, dh, design.accentColor, design.fontStyle, 12f * ws)
                    }
                    val monthX = pos.x
                    val dayX = monthX + monthW + 4
                    val idxMonthName = builder.addBlobSet(monthNames, blendAtX = monthX, blendAtY = dy)
                    val idxDay = builder.addBlobSet(dateDigits, blendAtX = dayX, blendAtY = dy)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_MONTH_NAME, idxMonthName, monthX, dy, monthW, dh)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_DAY_NUM, idxDay, dayX, dy, dw, dh)
                }
                DateFormatStyle.DD_MM_YY -> {
                    val dayX = pos.x
                    val slash1X = dayX + dw * 2 + 4
                    val monthX = slash1X + slashW + 2
                    val slash2X = monthX + dw * 2 + 4
                    val yearX = slash2X + slashW + 2
                    val idxDay = builder.addBlobSet(dateDigits, blendAtX = dayX, blendAtY = dy)
                    val idxSlash1 = builder.addBlobSet(listOf(slash), blendAtX = slash1X, blendAtY = dy)
                    val idxMonth = builder.addBlobSet(dateDigits, blendAtX = monthX, blendAtY = dy)
                    val idxSlash2 = builder.addBlobSet(listOf(slash), blendAtX = slash2X, blendAtY = dy)
                    val idxYear = builder.addBlobSet(dateDigits, blendAtX = yearX, blendAtY = dy)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_DAY_NUM, idxDay, dayX, dy, dw, dh)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_SEPARATOR, idxSlash1, slash1X, dy, slashW, dh)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_MONTH_NUM, idxMonth, monthX, dy, dw, dh)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_SEPARATOR, idxSlash2, slash2X, dy, slashW, dh)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_YEAR, idxYear, yearX, dy, dw, dh)
                }
            }
        }

        // DAY_NAME
        design.widgets[WidgetId.DAY_NAME]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.DAY_NAME)
            val size = design.widgetDimensions(WidgetId.DAY_NAME)
            val color = pos.colorOverride ?: design.accentColor
            val dayBadges = DAY_NAMES.map { name ->
                renderDayBadge(name, size.width, size.height, color, design.fontStyle, ws)
            }
            val idxDays = builder.addBlobSet(dayBadges, blendAtX = pos.x, blendAtY = pos.y)
            builder.addElement(
                MoyoungConstants.TYPE_C_ELEMENT_DAY_NAME,
                idxDays,
                pos.x,
                pos.y,
                size.width,
                size.height,
            )
        }

        // BATTERY
        design.widgets[WidgetId.BATTERY]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.BATTERY)
            val color = pos.colorOverride ?: MoyoungWatchFaceDesign.DEFAULT_GREEN
            val dw = (10 * ws).roundToInt().coerceAtLeast(7)
            val dh = (18 * ws).roundToInt().coerceAtLeast(13)
            val iconW = (14 * ws).roundToInt().coerceAtLeast(10)
            val bx = pos.x + iconW + 4
            val battDigits = (0..9).map { d ->
                renderDigitGlyph(d, dw, dh, color, design.fontStyle, null, false)
            }
            val idxBatt = builder.addBlobSet(battDigits, blendAtX = bx, blendAtY = pos.y)
            builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_BATT, idxBatt, bx, pos.y, dw, dh)
        }

        // TIME
        design.widgets[WidgetId.TIME]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.TIME)
            val timeColor = pos.colorOverride ?: design.timeColor
            val digitSize = design.timeDigitDimensions()
            val gap = (3 * ws).roundToInt().coerceAtLeast(2)
            val dimSegColor = if (noShadow && design.fontStyle == ClockFontStyle.SEVEN_SEGMENT) {
                ColorUtils.setAlphaComponent(timeColor, 34)
            } else {
                null
            }
            val timeDigits = (0..9).map { d ->
                renderDigitGlyph(
                    digit = d,
                    width = digitSize.width,
                    height = digitSize.height,
                    color = timeColor,
                    fontStyle = design.fontStyle,
                    dimSegmentColor = dimSegColor,
                    shadow = !noShadow,
                )
            }

            if (design.clockLayout == ClockLayout.STACKED) {
                val rowGap = (4 * ws).roundToInt().coerceAtLeast(2)
                val h1X = pos.x
                val h2X = h1X + digitSize.width + gap
                val row1Y = pos.y
                val row2Y = pos.y + digitSize.height + rowGap

                val idxH1 = builder.addBlobSet(timeDigits, blendAtX = h1X, blendAtY = row1Y)
                val idxH2 = builder.addBlobSet(timeDigits, blendAtX = h2X, blendAtY = row1Y)
                val idxM1 = builder.addBlobSet(timeDigits, blendAtX = h1X, blendAtY = row2Y)
                val idxM2 = builder.addBlobSet(timeDigits, blendAtX = h2X, blendAtY = row2Y)

                builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_TIME_H1, idxH1, h1X, row1Y, digitSize.width, digitSize.height)
                builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_TIME_H2, idxH2, h2X, row1Y, digitSize.width, digitSize.height)
                builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_TIME_M1, idxM1, h1X, row2Y, digitSize.width, digitSize.height)
                builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_TIME_M2, idxM2, h2X, row2Y, digitSize.width, digitSize.height)

                if (!design.is24Hour) {
                    val amPmX = h2X + digitSize.width + gap
                    val amPmY = row1Y + (4 * ws).roundToInt()
                    val amPmW = (16 * ws).roundToInt().coerceAtLeast(12)
                    val amPmH = (14 * ws).roundToInt().coerceAtLeast(10)
                    val amImg = renderTextGlyph("AM", amPmW, amPmH, design.statsColor, design.fontStyle, 10f * ws)
                    val pmImg = renderTextGlyph("PM", amPmW, amPmH, design.statsColor, design.fontStyle, 10f * ws)
                    val idxAm = builder.addBlobSet(listOf(amImg), blendAtX = amPmX, blendAtY = amPmY)
                    val idxPm = builder.addBlobSet(listOf(pmImg), blendAtX = amPmX, blendAtY = amPmY)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_TIME_AM, idxAm, amPmX, amPmY, amPmW, amPmH)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_TIME_PM, idxPm, amPmX, amPmY, amPmW, amPmH)
                }
            } else {
                val colonW = (digitSize.width * 0.34f).roundToInt().coerceAtLeast(6)
                val colon = renderColonGlyph(colonW, digitSize.height, design.accentColor, design.fontStyle)
                val h1X = pos.x
                val h2X = h1X + digitSize.width + gap
                val colonX = h2X + digitSize.width + gap
                val m1X = colonX + colonW + gap
                val m2X = m1X + digitSize.width + gap
                val ty = pos.y

                val idxH1 = builder.addBlobSet(timeDigits, blendAtX = h1X, blendAtY = ty)
                val idxH2 = builder.addBlobSet(timeDigits, blendAtX = h2X, blendAtY = ty)
                val idxColon = builder.addBlobSet(listOf(colon), blendAtX = colonX, blendAtY = ty)
                val idxM1 = builder.addBlobSet(timeDigits, blendAtX = m1X, blendAtY = ty)
                val idxM2 = builder.addBlobSet(timeDigits, blendAtX = m2X, blendAtY = ty)

                builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_TIME_H1, idxH1, h1X, ty, digitSize.width, digitSize.height)
                builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_TIME_H2, idxH2, h2X, ty, digitSize.width, digitSize.height)
                builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_SEPARATOR, idxColon, colonX, ty, colonW, digitSize.height)
                builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_TIME_M1, idxM1, m1X, ty, digitSize.width, digitSize.height)
                builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_TIME_M2, idxM2, m2X, ty, digitSize.width, digitSize.height)

                if (!design.is24Hour) {
                    val amPmX = m2X + digitSize.width + gap
                    val amPmY = ty + (4 * ws).roundToInt()
                    val amPmW = (16 * ws).roundToInt().coerceAtLeast(12)
                    val amPmH = (14 * ws).roundToInt().coerceAtLeast(10)
                    val amImg = renderTextGlyph("AM", amPmW, amPmH, design.statsColor, design.fontStyle, 10f * ws)
                    val pmImg = renderTextGlyph("PM", amPmW, amPmH, design.statsColor, design.fontStyle, 10f * ws)
                    val idxAm = builder.addBlobSet(listOf(amImg), blendAtX = amPmX, blendAtY = amPmY)
                    val idxPm = builder.addBlobSet(listOf(pmImg), blendAtX = amPmX, blendAtY = amPmY)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_TIME_AM, idxAm, amPmX, amPmY, amPmW, amPmH)
                    builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_TIME_PM, idxPm, amPmX, amPmY, amPmW, amPmH)
                }
            }
        }

        // STEPS_BAR
        design.widgets[WidgetId.STEPS_BAR]?.takeIf { it.enabled }?.let { pos ->
            val size = design.widgetDimensions(WidgetId.STEPS_BAR)
            val color = pos.colorOverride ?: design.accentColor
            val frames = (0..10).map { pctIdx ->
                renderStepsProgressFrame(pctIdx, size.width, size.height, color, design.statsColor)
            }
            val idxBar = builder.addBlobSet(frames, blendAtX = pos.x, blendAtY = pos.y)
            builder.addElement(
                MoyoungConstants.TYPE_C_ELEMENT_STEPS_PROGBAR,
                idxBar,
                pos.x,
                pos.y,
                size.width,
                size.height,
            )
        }

        // STEPS
        design.widgets[WidgetId.STEPS]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.STEPS)
            val color = pos.colorOverride ?: design.accentColor
            val dw = (13 * ws).roundToInt().coerceAtLeast(9)
            val dh = (22 * ws).roundToInt().coerceAtLeast(15)
            val iconW = (16 * ws).roundToInt().coerceAtLeast(12)
            val sx = pos.x + iconW + 4
            val stepDigits = (0..9).map { d ->
                renderDigitGlyph(d, dw, dh, color, design.fontStyle, null, !noShadow)
            }
            val idxSteps = builder.addBlobSet(stepDigits, blendAtX = sx, blendAtY = pos.y)
            builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_STEPS, idxSteps, sx, pos.y, dw, dh)
        }

        // HEART_RATE
        design.widgets[WidgetId.HEART_RATE]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.HEART_RATE)
            val color = pos.colorOverride ?: design.timeColor
            val dw = (12 * ws).roundToInt().coerceAtLeast(8)
            val dh = (20 * ws).roundToInt().coerceAtLeast(14)
            val iconW = (15 * ws).roundToInt().coerceAtLeast(11)
            val hx = pos.x + iconW + 4
            val hrDigits = (0..9).map { d ->
                renderDigitGlyph(d, dw, dh, color, design.fontStyle, null, !noShadow)
            }
            val idxHr = builder.addBlobSet(hrDigits, blendAtX = hx, blendAtY = pos.y)
            builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_HR, idxHr, hx, pos.y, dw, dh)
        }

        // CALORIES
        design.widgets[WidgetId.CALORIES]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.CALORIES)
            val color = pos.colorOverride ?: design.timeColor
            val dw = (12 * ws).roundToInt().coerceAtLeast(8)
            val dh = (20 * ws).roundToInt().coerceAtLeast(14)
            val iconW = (14 * ws).roundToInt().coerceAtLeast(10)
            val kx = pos.x + iconW + 4
            val kcalDigits = (0..9).map { d ->
                renderDigitGlyph(d, dw, dh, color, design.fontStyle, null, !noShadow)
            }
            val idxKcal = builder.addBlobSet(kcalDigits, blendAtX = kx, blendAtY = pos.y)
            builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_KCAL, idxKcal, kx, pos.y, dw, dh)
        }

        // WEATHER (0xD7: 10 digits + '-' + double-width °C + double-width °F)
        design.widgets[WidgetId.WEATHER]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.WEATHER)
            val color = pos.colorOverride ?: design.timeColor
            val dw = (11 * ws).roundToInt().coerceAtLeast(8)
            val dh = (19 * ws).roundToInt().coerceAtLeast(14)
            val iconW = (15 * ws).roundToInt().coerceAtLeast(11)
            val wx = pos.x + iconW + 4
            val weatherBlobs = ArrayList<Bitmap>(13)
            for (d in 0..9) {
                weatherBlobs.add(renderDigitGlyph(d, dw, dh, color, design.fontStyle, null, !noShadow))
            }
            weatherBlobs.add(renderTextGlyph("-", dw, dh, color, design.fontStyle, 14f * ws))
            weatherBlobs.add(renderTextGlyph("°C", dw * 2, dh, design.accentColor, design.fontStyle, 13f * ws))
            weatherBlobs.add(renderTextGlyph("°F", dw * 2, dh, design.accentColor, design.fontStyle, 13f * ws))
            val idxWeather = builder.addBlobSet(weatherBlobs, blendAtX = wx, blendAtY = pos.y)
            builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_WEATHER_TEMP, idxWeather, wx, pos.y, dw, dh)
        }

        // DISTANCE (0xA2 + 0xA5/0xA6)
        design.widgets[WidgetId.DISTANCE]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.DISTANCE)
            val color = pos.colorOverride ?: design.accentColor
            val dw = (11 * ws).roundToInt().coerceAtLeast(8)
            val dh = (19 * ws).roundToInt().coerceAtLeast(14)
            val iconW = (14 * ws).roundToInt().coerceAtLeast(10)
            val unitW = (22 * ws).roundToInt().coerceAtLeast(16)
            val dx = pos.x + iconW + 4
            val ux = dx + dw * 2 + 6
            val distDigits = (0..9).map { d ->
                renderDigitGlyph(d, dw, dh, color, design.fontStyle, null, !noShadow)
            }
            val unitIsMi = design.distanceUnit == DistanceUnit.MI
            val unitGlyph = renderTextGlyph(
                if (unitIsMi) "mi" else "km",
                unitW,
                dh,
                design.statsColor,
                design.fontStyle,
                12f * ws,
            )
            val idxDist = builder.addBlobSet(distDigits, blendAtX = dx, blendAtY = pos.y)
            val idxUnit = builder.addBlobSet(listOf(unitGlyph), blendAtX = ux, blendAtY = pos.y)
            builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_DIST, idxDist, dx, pos.y, dw, dh)
            builder.addElement(
                if (unitIsMi) MoyoungConstants.TYPE_C_ELEMENT_DIST_MI else MoyoungConstants.TYPE_C_ELEMENT_DIST_KM,
                idxUnit,
                ux,
                pos.y,
                unitW,
                dh,
            )
        }

        // BT_STATUS (0xC0 connected + 0xC1 disconnected)
        design.widgets[WidgetId.BT_STATUS]?.takeIf { it.enabled }?.let { pos ->
            val size = design.widgetDimensions(WidgetId.BT_STATUS)
            val color = pos.colorOverride ?: design.accentColor
            val btUp = renderBluetoothGlyph(size.width, size.height, color, connected = true)
            val btDown = renderBluetoothGlyph(size.width, size.height, MoyoungWatchFaceDesign.DEFAULT_RED, connected = false)
            val idxUp = builder.addBlobSet(listOf(btUp), blendAtX = pos.x, blendAtY = pos.y)
            val idxDown = builder.addBlobSet(listOf(btDown), blendAtX = pos.x, blendAtY = pos.y)
            builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_BTLINK_UP, idxUp, pos.x, pos.y, size.width, size.height)
            builder.addElement(MoyoungConstants.TYPE_C_ELEMENT_BTLINK_DOWN, idxDown, pos.x, pos.y, size.width, size.height)
        }

        return builder.build()
    }

    private fun drawBackgroundFill(canvas: Canvas, design: MoyoungWatchFaceDesign, paint: Paint) {
        val w = design.watchWidth.toFloat()
        val h = design.watchHeight.toFloat()
        val dir = if (design.secondaryBgColor == design.backgroundColor) {
            GradientDirection.SOLID
        } else {
            design.gradientDirection
        }
        when (dir) {
            GradientDirection.SOLID -> canvas.drawColor(design.backgroundColor)
            GradientDirection.VERTICAL -> {
                paint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    design.backgroundColor,
                    design.secondaryBgColor,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = null
            }
            GradientDirection.DIAGONAL -> {
                paint.shader = LinearGradient(
                    0f, 0f, w, h,
                    design.backgroundColor,
                    design.secondaryBgColor,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = null
            }
            GradientDirection.RADIAL -> {
                paint.shader = RadialGradient(
                    w / 2f,
                    h * 0.42f,
                    max(w, h) * 0.72f,
                    design.secondaryBgColor,
                    design.backgroundColor,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = null
            }
        }
    }

    private fun drawVignetteOverlay(canvas: Canvas, w: Int, h: Int, vignettePercent: Int) {
        val alpha = (vignettePercent * 230 / 100).coerceIn(0, 220)
        if (alpha <= 0) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w / 2f,
                h / 2f,
                max(w, h) * 0.68f,
                intArrayOf(Color.TRANSPARENT, Color.argb(alpha / 2, 0, 0, 0), Color.argb(alpha, 0, 0, 0)),
                floatArrayOf(0.45f, 0.78f, 1.0f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
    }

    private fun drawCroppedPhoto(
        canvas: Canvas,
        photo: Bitmap,
        dstW: Int,
        dstH: Int,
        zoom: Float,
        panX: Float,
        panY: Float,
    ) {
        val srcW = photo.width.toFloat()
        val srcH = photo.height.toFloat()
        if (srcW <= 0f || srcH <= 0f) return

        val baseScale = max(dstW / srcW, dstH / srcH)
        val totalScale = baseScale * zoom.coerceIn(1f, 3f)
        val scaledW = srcW * totalScale
        val scaledH = srcH * totalScale
        val maxOffsetX = ((scaledW - dstW) / 2f).coerceAtLeast(0f)
        val maxOffsetY = ((scaledH - dstH) / 2f).coerceAtLeast(0f)

        val left = (dstW - scaledW) / 2f + panX.coerceIn(-1f, 1f) * maxOffsetX
        val top = (dstH - scaledH) / 2f + panY.coerceIn(-1f, 1f) * maxOffsetY
        val dstRect = RectF(left, top, left + scaledW, top + scaledH)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(photo, null, dstRect, paint)
    }

    private fun applyPhotoFilterInPlace(bitmap: Bitmap, filter: PhotoFilter) {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        when (filter) {
            PhotoFilter.NONE -> return
            PhotoFilter.BW -> {
                for (i in pixels.indices) {
                    val p = pixels[i]
                    val lum = ((Color.red(p) * 77 + Color.green(p) * 150 + Color.blue(p) * 29) shr 8).coerceIn(0, 255)
                    pixels[i] = Color.argb(Color.alpha(p), lum, lum, lum)
                }
            }
            PhotoFilter.SEPIA -> {
                for (i in pixels.indices) {
                    val p = pixels[i]
                    val r = Color.red(p)
                    val g = Color.green(p)
                    val b = Color.blue(p)
                    val nr = (r * 0.393f + g * 0.769f + b * 0.189f).roundToInt().coerceIn(0, 255)
                    val ng = (r * 0.349f + g * 0.686f + b * 0.168f).roundToInt().coerceIn(0, 255)
                    val nb = (r * 0.272f + g * 0.534f + b * 0.131f).roundToInt().coerceIn(0, 255)
                    pixels[i] = Color.argb(Color.alpha(p), nr, ng, nb)
                }
            }
            PhotoFilter.VIVID -> {
                for (i in pixels.indices) {
                    val p = pixels[i]
                    val r = Color.red(p)
                    val g = Color.green(p)
                    val b = Color.blue(p)
                    val avg = (r + g + b) / 3f
                    val nr = (((r - avg) * 1.45f + avg - 128f) * 1.15f + 128f).roundToInt().coerceIn(0, 255)
                    val ng = (((g - avg) * 1.45f + avg - 128f) * 1.15f + 128f).roundToInt().coerceIn(0, 255)
                    val nb = (((b - avg) * 1.45f + avg - 128f) * 1.15f + 128f).roundToInt().coerceIn(0, 255)
                    pixels[i] = Color.argb(Color.alpha(p), nr, ng, nb)
                }
            }
            PhotoFilter.SOFT_BLUR -> {
                boxBlurPass(pixels, w, h)
                boxBlurPass(pixels, w, h)
            }
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private fun boxBlurPass(pixels: IntArray, w: Int, h: Int) {
        val radius = 3
        val temp = IntArray(pixels.size)
        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                var rSum = 0
                var gSum = 0
                var bSum = 0
                var count = 0
                val x0 = (x - radius).coerceAtLeast(0)
                val x1 = (x + radius).coerceAtMost(w - 1)
                for (nx in x0..x1) {
                    val c = pixels[rowOff + nx]
                    rSum += (c shr 16) and 0xFF
                    gSum += (c shr 8) and 0xFF
                    bSum += c and 0xFF
                    count++
                }
                temp[rowOff + x] = (0xFF shl 24) or ((rSum / count) shl 16) or ((gSum / count) shl 8) or (bSum / count)
            }
        }
        for (x in 0 until w) {
            for (y in 0 until h) {
                var rSum = 0
                var gSum = 0
                var bSum = 0
                var count = 0
                val y0 = (y - radius).coerceAtLeast(0)
                val y1 = (y + radius).coerceAtMost(h - 1)
                for (ny in y0..y1) {
                    val c = temp[ny * w + x]
                    rSum += (c shr 16) and 0xFF
                    gSum += (c shr 8) and 0xFF
                    bSum += c and 0xFF
                    count++
                }
                pixels[y * w + x] = (0xFF shl 24) or ((rSum / count) shl 16) or ((gSum / count) shl 8) or (bSum / count)
            }
        }
    }

    private fun drawSportyDecorations(canvas: Canvas, design: MoyoungWatchFaceDesign) {
        val w = design.watchWidth.toFloat()
        val h = design.watchHeight.toFloat()
        val s = design.scale()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        paint.color = Color.argb(38, 255, 255, 255)
        paint.strokeWidth = max(1f, s)
        val topOffset = 42f * s
        val step = 12f * s
        var x = -h
        while (x < w + h) {
            canvas.drawLine(x, topOffset, x - (h - topOffset), h, paint)
            x += step
        }

        paint.style = Paint.Style.FILL
        paint.color = design.accentColor
        val topStripe1 = Path().apply {
            moveTo(8f * s, 4f * s)
            lineTo(72f * s, 4f * s)
            lineTo(66f * s, 8f * s)
            lineTo(8f * s, 8f * s)
            close()
        }
        canvas.drawPath(topStripe1, paint)

        paint.color = design.statsColor
        val topStripe2 = Path().apply {
            moveTo(76f * s, 4f * s)
            lineTo(102f * s, 4f * s)
            lineTo(96f * s, 8f * s)
            lineTo(70f * s, 8f * s)
            close()
        }
        canvas.drawPath(topStripe2, paint)

        paint.color = design.accentColor
        val bottomStripe = Path().apply {
            moveTo(w - 100f * s, h - 7f * s)
            lineTo(w - 8f * s, h - 7f * s)
            lineTo(w - 8f * s, h - 4f * s)
            lineTo(w - 106f * s, h - 4f * s)
            close()
        }
        canvas.drawPath(bottomStripe, paint)
    }

    private fun drawWidgetScrims(canvas: Canvas, design: MoyoungWatchFaceDesign) {
        val cardStyle = design.effectiveCardStyle()
        if (cardStyle == CardStyle.NONE) return
        val s = design.scale()
        val alphaFill = (design.cardOpacityPercent * 255 / 100).coerceIn(40, 255)
        val baseCardColor = if (design.photoBitmap != null) {
            Color.rgb(16, 22, 32)
        } else {
            ColorUtils.blendARGB(design.backgroundColor, Color.WHITE, 0.06f)
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = ColorUtils.setAlphaComponent(baseCardColor, alphaFill)
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, s * if (cardStyle == CardStyle.OUTLINE) 1.4f else 1f)
            color = ColorUtils.setAlphaComponent(
                design.accentColor,
                if (cardStyle == CardStyle.OUTLINE) 185 else 85,
            )
        }
        val padX = 7f * s
        val padY = 5f * s

        for (bounds in design.enabledWidgetBounds()) {
            if (bounds.id == WidgetId.STEPS_BAR) continue
            val rect = RectF(
                (bounds.x - padX).coerceAtLeast(2f),
                (bounds.y - padY).coerceAtLeast(2f),
                (bounds.x + bounds.width + padX).coerceAtMost(design.watchWidth - 2f),
                (bounds.y + bounds.height + padY).coerceAtMost(design.watchHeight - 2f),
            )
            val radius = if (cardStyle == CardStyle.PILL) rect.height() / 2f else 8f * s
            if (cardStyle != CardStyle.OUTLINE) {
                canvas.drawRoundRect(rect, radius, radius, fillPaint)
            }
            canvas.drawRoundRect(rect, radius, radius, strokePaint)
        }
    }

    private fun drawStaticWidgetIcons(canvas: Canvas, design: MoyoungWatchFaceDesign) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Battery icon + '%' suffix
        design.widgets[WidgetId.BATTERY]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.BATTERY)
            val green = pos.colorOverride ?: MoyoungWatchFaceDesign.DEFAULT_GREEN
            val bx = pos.x.toFloat()
            val by = pos.y + 3f * ws
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = max(1f, ws)
            paint.color = green
            canvas.drawRect(bx, by, bx + 11f * ws, by + 10f * ws, paint)
            paint.style = Paint.Style.FILL
            canvas.drawRect(bx + 11f * ws, by + 3f * ws, bx + 13f * ws, by + 7f * ws, paint)
            canvas.drawRect(bx + 2f * ws, by + 2f * ws, bx + 9f * ws, by + 8f * ws, paint)

            val dw = (10 * ws).roundToInt().coerceAtLeast(7)
            val iconW = (14 * ws).roundToInt().coerceAtLeast(10)
            val pctX = bx + iconW + 4 + dw * 3 + 5
            paint.color = ColorUtils.setAlphaComponent(pos.colorOverride ?: design.timeColor, 200)
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textSize = 12f * ws
            canvas.drawText("%", pctX, pos.y + 14f * ws, paint)
        }

        // Steps sporty bars icon
        design.widgets[WidgetId.STEPS]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.STEPS)
            paint.style = Paint.Style.FILL
            paint.color = pos.colorOverride ?: design.accentColor
            val sx = pos.x.toFloat()
            val sy = pos.y.toFloat()
            canvas.drawRoundRect(RectF(sx + 1f * ws, sy + 2f * ws, sx + 6f * ws, sy + 16f * ws), 3f * ws, 3f * ws, paint)
            canvas.drawRoundRect(RectF(sx + 9f * ws, sy + 6f * ws, sx + 14f * ws, sy + 20f * ws), 3f * ws, 3f * ws, paint)
        }

        // Heart icon
        design.widgets[WidgetId.HEART_RATE]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.HEART_RATE)
            paint.style = Paint.Style.FILL
            paint.color = MoyoungWatchFaceDesign.DEFAULT_RED
            val hx = pos.x.toFloat()
            val hy = pos.y + 3f * ws
            canvas.drawCircle(hx + 4f * ws, hy + 4f * ws, 3.5f * ws, paint)
            canvas.drawCircle(hx + 10f * ws, hy + 4f * ws, 3.5f * ws, paint)
            val tri = Path().apply {
                moveTo(hx + 0.8f * ws, hy + 5.5f * ws)
                lineTo(hx + 13.2f * ws, hy + 5.5f * ws)
                lineTo(hx + 7f * ws, hy + 13.5f * ws)
                close()
            }
            canvas.drawPath(tri, paint)
        }

        // Flame icon
        design.widgets[WidgetId.CALORIES]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.CALORIES)
            paint.style = Paint.Style.FILL
            paint.color = design.statsColor
            val kx = pos.x.toFloat()
            val ky = pos.y + 2f * ws
            val flame = Path().apply {
                moveTo(kx + 7f * ws, ky)
                lineTo(kx + 12f * ws, ky + 9f * ws)
                lineTo(kx + 9f * ws, ky + 15f * ws)
                lineTo(kx + 4f * ws, ky + 15f * ws)
                lineTo(kx + 1.5f * ws, ky + 8f * ws)
                close()
            }
            canvas.drawPath(flame, paint)
        }

        // Weather sun/cloud icon
        design.widgets[WidgetId.WEATHER]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.WEATHER)
            val wx = pos.x.toFloat()
            val wy = pos.y + 2f * ws
            paint.style = Paint.Style.FILL
            paint.color = design.statsColor
            canvas.drawCircle(wx + 9f * ws, wy + 5f * ws, 4f * ws, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(wx + 5.5f * ws, wy + 10f * ws, 3.8f * ws, paint)
            canvas.drawCircle(wx + 9.5f * ws, wy + 10.5f * ws, 3.4f * ws, paint)
            canvas.drawRect(wx + 3.5f * ws, wy + 10f * ws, wx + 11.5f * ws, wy + 13.8f * ws, paint)
        }

        // Distance pin icon
        design.widgets[WidgetId.DISTANCE]?.takeIf { it.enabled }?.let { pos ->
            val ws = design.widgetScaleFactor(WidgetId.DISTANCE)
            val dx = pos.x.toFloat()
            val dy = pos.y + 2f * ws
            paint.style = Paint.Style.FILL
            paint.color = pos.colorOverride ?: design.accentColor
            canvas.drawCircle(dx + 6.5f * ws, dy + 5.5f * ws, 4.8f * ws, paint)
            val tip = Path().apply {
                moveTo(dx + 2.5f * ws, dy + 7.5f * ws)
                lineTo(dx + 10.5f * ws, dy + 7.5f * ws)
                lineTo(dx + 6.5f * ws, dy + 15f * ws)
                close()
            }
            canvas.drawPath(tip, paint)
            paint.color = design.backgroundColor
            canvas.drawCircle(dx + 6.5f * ws, dy + 5.5f * ws, 1.8f * ws, paint)
        }
    }

    private fun drawCustomLabel(canvas: Canvas, design: MoyoungWatchFaceDesign) {
        val pos = design.widgets[WidgetId.CUSTOM_LABEL]?.takeIf { it.enabled } ?: return
        val ws = design.widgetScaleFactor(WidgetId.CUSTOM_LABEL)
        val label = design.customLabel.trim().ifEmpty { "MY WATCH" }
        val size = design.widgetDimensions(WidgetId.CUSTOM_LABEL)
        val color = pos.colorOverride ?: design.timeColor
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = 13f * ws
            typeface = when (design.fontStyle) {
                ClockFontStyle.MODERN_MONO -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                else -> Typeface.DEFAULT_BOLD
            }
        }
        val bounds = Rect()
        paint.getTextBounds(label, 0, label.length, bounds)
        val cx = pos.x + size.width / 2f
        val baseline = pos.y + size.height / 2f - (bounds.top + bounds.bottom) / 2f
        if (design.effectiveCardStyle() == CardStyle.NONE) {
            paint.color = Color.argb(150, 0, 0, 0)
            canvas.drawText(label, cx + 1f, baseline + 1f, paint)
        }
        paint.color = color
        canvas.drawText(label, cx, baseline, paint)
    }

    private fun renderDigitGlyph(
        digit: Int,
        width: Int,
        height: Int,
        color: Int,
        fontStyle: ClockFontStyle,
        dimSegmentColor: Int?,
        shadow: Boolean,
    ): Bitmap {
        if (fontStyle == ClockFontStyle.SEVEN_SEGMENT) {
            return renderSevenSegmentDigit(digit, width, height, color, dimSegmentColor)
        }
        val out = createBitmap(width, height)
        val canvas = Canvas(out)
        val typeface = if (fontStyle == ClockFontStyle.MODERN_MONO) {
            Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        } else {
            Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            this.textAlign = Paint.Align.CENTER
            this.textSize = height * 0.90f
        }
        val text = digit.toString()
        val bounds = Rect()
        paint.getTextBounds(text, 0, text.length, bounds)
        val baseline = height / 2f - (bounds.top + bounds.bottom) / 2f
        val cx = width / 2f

        if (fontStyle == ClockFontStyle.OUTLINE) {
            paint.style = Paint.Style.FILL
            paint.color = ColorUtils.setAlphaComponent(color, 38)
            canvas.drawText(text, cx, baseline, paint)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = max(1.5f, height * 0.065f)
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = color
            canvas.drawText(text, cx, baseline, paint)
            return out
        }

        if (shadow) {
            paint.color = Color.argb(140, 0, 0, 0)
            canvas.drawText(text, cx + 1.5f, baseline + 1.5f, paint)
        }
        paint.color = color
        canvas.drawText(text, cx, baseline, paint)
        return out
    }

    private fun renderSevenSegmentDigit(
        digit: Int,
        width: Int,
        height: Int,
        color: Int,
        dimSegmentColor: Int?,
    ): Bitmap {
        val slant = 0.07f
        val out = createBitmap(width, height)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        val w = width.toFloat()
        val h = height.toFloat()
        val padX = max(1f, w * 0.08f)
        val padY = max(1f, h * 0.06f)
        val t = max(2f, min(w, h) * 0.155f)
        val gap = max(0.8f, t * 0.18f)
        val skewMax = h * slant

        fun sx(x: Float, y: Float): Float = x + skewMax * (1f - y / h)

        val x1 = w - padX - skewMax
        val ym = h / 2f
        val y1 = h - padY

        fun drawHSeg(yc: Float, segColor: Int) {
            val ht = t / 2f
            val lx = padX + gap
            val rx = x1 - gap
            val path = Path().apply {
                moveTo(sx(lx + ht, yc - ht), yc - ht)
                lineTo(sx(rx - ht, yc - ht), yc - ht)
                lineTo(sx(rx, yc), yc)
                lineTo(sx(rx - ht, yc + ht), yc + ht)
                lineTo(sx(lx + ht, yc + ht), yc + ht)
                lineTo(sx(lx, yc), yc)
                close()
            }
            paint.color = segColor
            canvas.drawPath(path, paint)
        }

        fun drawVSeg(xc: Float, ytRaw: Float, ybRaw: Float, segColor: Int) {
            val ht = t / 2f
            val yt = ytRaw + gap
            val yb = ybRaw - gap
            val path = Path().apply {
                moveTo(sx(xc, yt), yt)
                lineTo(sx(xc + ht, yt + ht), yt + ht)
                lineTo(sx(xc + ht, yb - ht), yb - ht)
                lineTo(sx(xc, yb), yb)
                lineTo(sx(xc - ht, yb - ht), yb - ht)
                lineTo(sx(xc - ht, yt + ht), yt + ht)
                close()
            }
            paint.color = segColor
            canvas.drawPath(path, paint)
        }

        val mask = SEGMENT_MASKS[digit.coerceIn(0, 9)]
        val segColors = IntArray(7) { idx ->
            when {
                mask[idx] -> color
                dimSegmentColor != null -> dimSegmentColor
                else -> Color.TRANSPARENT
            }
        }
        if (segColors[0] != Color.TRANSPARENT) drawHSeg(padY + t / 2f, segColors[0])
        if (segColors[1] != Color.TRANSPARENT) drawVSeg(x1 - t / 2f, padY + t / 2f, ym, segColors[1])
        if (segColors[2] != Color.TRANSPARENT) drawVSeg(x1 - t / 2f, ym, y1 - t / 2f, segColors[2])
        if (segColors[3] != Color.TRANSPARENT) drawHSeg(y1 - t / 2f, segColors[3])
        if (segColors[4] != Color.TRANSPARENT) drawVSeg(padX + t / 2f, ym, y1 - t / 2f, segColors[4])
        if (segColors[5] != Color.TRANSPARENT) drawVSeg(padX + t / 2f, padY + t / 2f, ym, segColors[5])
        if (segColors[6] != Color.TRANSPARENT) drawHSeg(ym, segColors[6])
        return out
    }

    private fun renderColonGlyph(
        width: Int,
        height: Int,
        color: Int,
        fontStyle: ClockFontStyle,
    ): Bitmap {
        val out = createBitmap(width, height)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = if (fontStyle == ClockFontStyle.OUTLINE) Paint.Style.STROKE else Paint.Style.FILL
            strokeWidth = max(1.2f, width * 0.2f)
            this.color = color
        }
        val cx = width / 2f
        val r = max(2f, width * 0.28f)
        for (yc in floatArrayOf(height * 0.34f, height * 0.66f)) {
            if (fontStyle == ClockFontStyle.SEVEN_SEGMENT) {
                val path = Path().apply {
                    moveTo(cx + 1f, yc - r)
                    lineTo(cx + r + 1f, yc)
                    lineTo(cx - 1f, yc + r)
                    lineTo(cx - r - 1f, yc)
                    close()
                }
                canvas.drawPath(path, paint)
            } else {
                canvas.drawCircle(cx, yc, r, paint)
            }
        }
        return out
    }

    private fun renderTextGlyph(
        text: String,
        width: Int,
        height: Int,
        color: Int,
        fontStyle: ClockFontStyle,
        textSizePx: Float,
    ): Bitmap {
        val out = createBitmap(width, height)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            this.textAlign = Paint.Align.CENTER
            this.textSize = textSizePx
            this.typeface = when (fontStyle) {
                ClockFontStyle.MODERN_MONO -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                else -> Typeface.DEFAULT_BOLD
            }
        }
        val bounds = Rect()
        paint.getTextBounds(text, 0, text.length, bounds)
        val baseline = height / 2f - (bounds.top + bounds.bottom) / 2f
        canvas.drawText(text, width / 2f, baseline, paint)
        return out
    }

    private fun renderDayBadge(
        day: String,
        width: Int,
        height: Int,
        accentColor: Int,
        fontStyle: ClockFontStyle,
        s: Float,
    ): Bitmap {
        val out = createBitmap(width, height)
        val canvas = Canvas(out)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(235, 22, 32, 46)
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, s)
            color = ColorUtils.setAlphaComponent(accentColor, 200)
        }
        val rect = RectF(0.5f, 0.5f, width - 0.5f, height - 0.5f)
        val radius = 4f * s
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        canvas.drawRoundRect(rect, radius, radius, strokePaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textAlign = Paint.Align.CENTER
            textSize = 12f * s
            typeface = if (fontStyle == ClockFontStyle.MODERN_MONO) {
                Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            } else {
                Typeface.DEFAULT_BOLD
            }
        }
        val bounds = Rect()
        textPaint.getTextBounds(day, 0, day.length, bounds)
        val baseline = height / 2f - (bounds.top + bounds.bottom) / 2f
        canvas.drawText(day, width / 2f, baseline, textPaint)
        return out
    }

    private fun renderBluetoothGlyph(
        width: Int,
        height: Int,
        color: Int,
        connected: Boolean,
    ): Bitmap {
        val out = createBitmap(width, height)
        val canvas = Canvas(out)
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) * 0.34f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, width * 0.1f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = if (connected) color else ColorUtils.setAlphaComponent(color, 180)
        }
        val btPath = Path().apply {
            moveTo(cx - r * 0.55f, cy - r * 0.45f)
            lineTo(cx + r * 0.55f, cy + r * 0.45f)
            lineTo(cx, cy + r * 0.95f)
            lineTo(cx, cy - r * 0.95f)
            lineTo(cx + r * 0.55f, cy - r * 0.45f)
            lineTo(cx - r * 0.55f, cy + r * 0.45f)
        }
        canvas.drawPath(btPath, paint)
        if (!connected) {
            paint.strokeWidth = max(1.6f, width * 0.11f)
            canvas.drawLine(cx - r * 0.85f, cy - r * 0.85f, cx + r * 0.85f, cy + r * 0.85f, paint)
        }
        return out
    }

    private fun renderStepsProgressFrame(
        pctIdx: Int,
        width: Int,
        height: Int,
        accentColor: Int,
        statsColor: Int,
    ): Bitmap {
        val out = createBitmap(width, height)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val segments = 10
        val gap = 3f
        val segW = (width - gap * (segments - 1)) / segments
        val top = 1f
        val bottom = (height - 1f).coerceAtLeast(top + 2f)
        for (idx in 0 until segments) {
            val x0 = idx * (segW + gap)
            val x1 = x0 + segW
            paint.color = when {
                idx in 8 until pctIdx -> statsColor
                idx < pctIdx -> accentColor
                else -> Color.rgb(30, 40, 54)
            }
            canvas.drawRect(x0, top, x1, bottom, paint)
        }
        return out
    }
}
