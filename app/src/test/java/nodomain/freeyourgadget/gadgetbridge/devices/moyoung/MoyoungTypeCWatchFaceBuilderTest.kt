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

import android.graphics.Color
import androidx.core.graphics.createBitmap
import nodomain.freeyourgadget.gadgetbridge.test.TestBase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MoyoungTypeCWatchFaceBuilderTest : TestBase() {
    @Test
    fun rgb565AndRleLine_roundTripSolidAndStripedBitmaps() {
        val w = 240
        val h = 100
        val bmp = createBitmap(w, h)
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val rowColor = if (y < 50) Color.RED else Color.BLUE
            for (x in 0 until w) {
                pixels[y * w + x] = rowColor
            }
        }
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)

        val raw = TypeCFaceBuilder.bitmapToRgb565Be(bmp)
        assertEquals(w * h * 2, raw.size)

        val rle = TypeCFaceBuilder.encodeRleLine(raw, w, h)
        assertNotNull(rle)
        assertTrue(rle!!.size < raw.size)
        assertEquals(0x08, rle[0].toInt() and 0xFF)
        assertEquals(0x21, rle[1].toInt() and 0xFF)

        val decoded = MoyoungTypeCWatchFaceFile.decodeRgb565Blob(rle, 0, rle.size, w, h)
        assertEquals(Color.RED, decoded.getPixel(0, 0))
        assertEquals(Color.RED, decoded.getPixel(w - 1, 49))
        assertEquals(Color.BLUE, decoded.getPixel(0, 50))
        assertEquals(Color.BLUE, decoded.getPixel(w - 1, h - 1))
    }

    @Test
    fun rleLine_splitsRunsOver255PixelsCleanly() {
        val w = 260
        val h = 4
        val bmp = createBitmap(w, h)
        bmp.eraseColor(Color.GREEN)

        val raw = TypeCFaceBuilder.bitmapToRgb565Be(bmp)
        val rle = TypeCFaceBuilder.encodeRleLine(raw, w, h)
        assertNotNull(rle)

        val decoded = MoyoungTypeCWatchFaceFile.decodeRgb565Blob(rle!!, 0, rle.size, w, h)
        assertEquals(Color.GREEN, decoded.getPixel(0, 0))
        assertEquals(Color.GREEN, decoded.getPixel(255, 2))
        assertEquals(Color.GREEN, decoded.getPixel(259, 3))
    }

    @Test
    fun rleLine_fallsBackToRawWhenNoisyOrExceeding64k() {
        val w = 240
        val h = 280
        val bmp = createBitmap(w, h)
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                pixels[y * w + x] = if ((x + y) % 2 == 0) Color.WHITE else Color.BLACK
            }
        }
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)

        val raw = TypeCFaceBuilder.bitmapToRgb565Be(bmp)
        assertNull(TypeCFaceBuilder.encodeRleLine(raw, w, h))

        val encoded = TypeCFaceBuilder.encodeBlob(bmp, compress = true)
        assertEquals(raw.size, encoded.size)
    }

    @Test
    fun typeCFaceBuilder_deduplicatesIdenticalBlobsAndEnforcesLimits() {
        val bg = createBitmap(240, 280).apply { eraseColor(Color.BLACK) }
        val pv = createBitmap(140, 163).apply { eraseColor(Color.DKGRAY) }
        val builder = TypeCFaceBuilder(bg, pv, faceNumber = 50200)

        val glyph = createBitmap(10, 18).apply { eraseColor(Color.argb(180, 0, 229, 255)) }
        val idx1 = builder.addBlobSet(listOf(glyph), blendAtX = 20, blendAtY = 20)
        val idx2 = builder.addBlobSet(listOf(glyph), blendAtX = 80, blendAtY = 20)
        assertEquals(idx1, idx2)

        // Different underlying pixels should not deduplicate
        val stripedBg = createBitmap(240, 280).apply {
            val bgPixels = IntArray(240 * 280) { Color.BLACK }
            for (y in 0 until 280) {
                for (x in 80 until 120) {
                    bgPixels[y * 240 + x] = Color.RED
                }
            }
            setPixels(bgPixels, 0, 240, 0, 0, 240, 280)
        }
        val stripedBuilder = TypeCFaceBuilder(stripedBg, pv)
        val s1 = stripedBuilder.addBlobSet(listOf(glyph), blendAtX = 20, blendAtY = 20)
        val s2 = stripedBuilder.addBlobSet(listOf(glyph), blendAtX = 80, blendAtY = 20)
        assertNotEquals(s1, s2)

        val blended = TypeCFaceBuilder.compositeOnBackground(stripedBg, glyph, 80, 20)
        val blendedPixel = blended.getPixel(0, 0)
        assertTrue(Color.red(blendedPixel) > 0)
        assertTrue(Color.blue(blendedPixel) > 100)

        assertThrows(TypeCFaceBudgetException::class.java) {
            val overflow = TypeCFaceBuilder(bg, pv)
            val bigSet = (0 until 250).map { idx ->
                createBitmap(2, 2).apply { eraseColor(Color.rgb(idx % 256, 0, 0)) }
            }
            overflow.addBlobSet(bigSet)
        }
    }

    @Test
    fun renderer_buildsValidSportyAndPhotoDesignsUnderBsw016Budget() {
        val sportyDesign = MoyoungWatchFaceDesign(
            watchWidth = 240,
            watchHeight = 280,
            previewWidth = 140,
            previewHeight = 163,
            is24Hour = false,
        ).withPreset(DesignPreset.SPORTY_HUD)

        val sportyBuilt = MoyoungTypeCFaceRenderer.buildTypeCWatchFace(sportyDesign, faceNumber = 50101)
        val sportyParsed = MoyoungTypeCWatchFaceFile(sportyBuilt.bytes)
        assertTrue(sportyParsed.isValid)
        assertEquals(240, sportyParsed.width)
        assertEquals(280, sportyParsed.height)
        assertEquals(50101, sportyParsed.faceNumber)
        assertTrue(sportyParsed.dataCount in 1..MoyoungConstants.TYPE_C_MAX_ELEMENTS)
        assertTrue(sportyParsed.blobCount in 1..MoyoungConstants.TYPE_C_MAX_BLOBS)
        assertNotNull(sportyParsed.decodePreview(140, 163))
        assertTrue(sportyBuilt.bytes.size <= 524_288)

        // Verify header face_number and little-endian encoding match parser expectations
        val header = ByteBuffer.wrap(sportyBuilt.bytes, 0, MoyoungConstants.TYPE_C_HEADER_SIZE)
            .order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x81, header.get(0).toInt() and 0xFF)
        assertEquals(sportyBuilt.dataCount, header.get(1).toInt() and 0xFF)
        assertEquals(sportyBuilt.blobCount, header.get(2).toInt() and 0xFF)

        // Synthetic noisy photo with ALL widgets enabled and no scrim
        val photo = createBitmap(300, 350)
        val photoPixels = IntArray(300 * 350)
        for (i in photoPixels.indices) {
            photoPixels[i] = Color.rgb((i * 7) % 256, (i * 13) % 256, (i * 29) % 256)
        }
        photo.setPixels(photoPixels, 0, 300, 0, 0, 300, 350)

        val allEnabled = WidgetId.entries.associateWith { id ->
            val base = sportyDesign.widgets[id] ?: WidgetPlacement(true, 10, 10)
            base.copy(enabled = true)
        }
        val photoDesign = sportyDesign.withPreset(DesignPreset.PHOTO_MINIMAL).copy(
            photoBitmap = photo,
            showCardScrim = false,
            timeSize = TimeSize.LARGE,
            fontStyle = ClockFontStyle.BOLD_SANS,
            widgets = allEnabled,
        ).clamped()

        val photoBuilt = MoyoungTypeCFaceRenderer.buildTypeCWatchFace(photoDesign, faceNumber = 50102)
        val photoParsed = MoyoungTypeCWatchFaceFile(photoBuilt.bytes)
        assertTrue(photoParsed.isValid)
        assertEquals(240, photoParsed.width)
        assertEquals(280, photoParsed.height)
        assertTrue(photoParsed.dataCount <= MoyoungConstants.TYPE_C_MAX_ELEMENTS)
        assertTrue(photoParsed.blobCount <= MoyoungConstants.TYPE_C_MAX_BLOBS)
        assertTrue(photoBuilt.bytes.size <= 524_288)
        assertNotNull(photoParsed.decodePreview(140, 163))
    }

    @Test
    fun clamped_keepsWidgetsWithinWatchBounds() {
        val design = MoyoungWatchFaceDesign(watchWidth = 240, watchHeight = 280).copy(
            widgets = mapOf(
                WidgetId.TIME to WidgetPlacement(true, 999, 999),
                WidgetId.DATE to WidgetPlacement(true, -50, -20),
            )
        ).clamped()

        val timeSize = design.widgetDimensions(WidgetId.TIME)
        val timePos = design.widgets[WidgetId.TIME]!!
        assertEquals(240 - timeSize.width, timePos.x)
        assertEquals(280 - timeSize.height, timePos.y)

        val datePos = design.widgets[WidgetId.DATE]!!
        assertEquals(0, datePos.x)
        assertEquals(0, datePos.y)
    }

    @Test
    fun renderer_supportsStackedClockNewWidgetsAndPhotoFilters() {
        val photo = createBitmap(240, 280).apply { eraseColor(Color.rgb(60, 120, 200)) }
        val base = MoyoungWatchFaceDesign(
            watchWidth = 240,
            watchHeight = 280,
            previewWidth = 140,
            previewHeight = 163,
        ).withPreset(DesignPreset.CLASSIC_STACKED)

        val widgets = base.widgets.toMutableMap()
        widgets[WidgetId.WEATHER] = WidgetPlacement(true, 150, 190, WidgetScale.LARGE, Color.YELLOW)
        widgets[WidgetId.DISTANCE] = WidgetPlacement(true, 16, 200, WidgetScale.SMALL, null)
        widgets[WidgetId.BT_STATUS] = WidgetPlacement(true, 200, 16)
        widgets[WidgetId.CUSTOM_LABEL] = WidgetPlacement(true, 60, 256)

        val customDesign = base.copy(
            clockLayout = ClockLayout.STACKED,
            fontStyle = ClockFontStyle.OUTLINE,
            dateFormat = DateFormatStyle.MMM_DD,
            distanceUnit = DistanceUnit.MI,
            cardStyle = CardStyle.PILL,
            cardOpacityPercent = 75,
            photoBitmap = photo,
            photoFilter = PhotoFilter.SOFT_BLUR,
            vignettePercent = 40,
            customLabel = "GADGETBRIDGE",
            widgets = widgets,
        ).clamped()

        val built = MoyoungTypeCFaceRenderer.buildTypeCWatchFace(customDesign, faceNumber = 50301)
        val parsed = MoyoungTypeCWatchFaceFile(built.bytes)
        assertTrue(parsed.isValid)
        assertTrue(parsed.dataCount <= MoyoungConstants.TYPE_C_MAX_ELEMENTS)
        assertTrue(parsed.blobCount <= MoyoungConstants.TYPE_C_MAX_BLOBS)
        assertTrue(built.bytes.size <= 524_288)

        val elementTypes = HashSet<Int>()
        for (i in 0 until parsed.dataCount) {
            val elType = built.bytes[5 + i * 10].toInt() and 0xFF
            elementTypes.add(elType)
        }
        assertTrue(elementTypes.contains(MoyoungConstants.TYPE_C_ELEMENT_MONTH_NAME))
        assertTrue(elementTypes.contains(MoyoungConstants.TYPE_C_ELEMENT_WEATHER_TEMP))
        assertTrue(elementTypes.contains(MoyoungConstants.TYPE_C_ELEMENT_DIST))
        assertTrue(elementTypes.contains(MoyoungConstants.TYPE_C_ELEMENT_DIST_MI))
        assertTrue(elementTypes.contains(MoyoungConstants.TYPE_C_ELEMENT_BTLINK_UP))
        assertTrue(elementTypes.contains(MoyoungConstants.TYPE_C_ELEMENT_BTLINK_DOWN))
    }

    @Test
    fun presetStore_roundTripsJsonAndPersistsWithPhoto() {
        val context = RuntimeEnvironment.getApplication()
        val photo = createBitmap(48, 56).apply { eraseColor(Color.MAGENTA) }
        val base = MoyoungWatchFaceDesign().withPreset(DesignPreset.SPORTY_HUD)
        val updatedWidgets = base.widgets.toMutableMap()
        updatedWidgets[WidgetId.WEATHER] = WidgetPlacement(true, 142, 166, WidgetScale.LARGE, Color.CYAN)

        val design = base.copy(
            clockLayout = ClockLayout.STACKED,
            fontStyle = ClockFontStyle.OUTLINE,
            dateFormat = DateFormatStyle.DD_MM_YY,
            distanceUnit = DistanceUnit.MI,
            gradientDirection = GradientDirection.RADIAL,
            photoFilter = PhotoFilter.SEPIA,
            vignettePercent = 35,
            cardStyle = CardStyle.OUTLINE,
            cardOpacityPercent = 70,
            customLabel = "HI WATCH",
            photoBitmap = photo,
            widgets = updatedWidgets,
        ).clamped()

        val saved = MoyoungWatchFacePresetStore.savePreset(context, "My Custom", design)
        assertTrue(saved.hasPhoto)

        val listed = MoyoungWatchFacePresetStore.listPresets(context)
        assertTrue(listed.any { it.id == saved.id && it.name == "My Custom" })

        val loaded = MoyoungWatchFacePresetStore.loadPreset(context, saved.id, 240, 280, 140, 163)
        assertNotNull(loaded)
        assertEquals(ClockLayout.STACKED, loaded!!.clockLayout)
        assertEquals(ClockFontStyle.OUTLINE, loaded.fontStyle)
        assertEquals(DateFormatStyle.DD_MM_YY, loaded.dateFormat)
        assertEquals(DistanceUnit.MI, loaded.distanceUnit)
        assertEquals(GradientDirection.RADIAL, loaded.gradientDirection)
        assertEquals(PhotoFilter.SEPIA, loaded.photoFilter)
        assertEquals(35, loaded.vignettePercent)
        assertEquals(CardStyle.OUTLINE, loaded.cardStyle)
        assertEquals(70, loaded.cardOpacityPercent)
        assertEquals("HI WATCH", loaded.customLabel)
        assertNotNull(loaded.photoBitmap)
        assertEquals(WidgetScale.LARGE, loaded.widgets[WidgetId.WEATHER]?.scale)
        assertEquals(Color.CYAN, loaded.widgets[WidgetId.WEATHER]?.colorOverride)

        MoyoungWatchFacePresetStore.deletePreset(context, saved.id)
        val afterDelete = MoyoungWatchFacePresetStore.listPresets(context)
        assertFalse(afterDelete.any { it.id == saved.id })
    }
}
