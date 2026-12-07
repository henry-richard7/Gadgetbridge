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
import android.graphics.Color
import android.os.Build
import androidx.core.graphics.createBitmap
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class TypeCFaceElement(
    val type: Int,
    val blobIndex: Int,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
)

data class BuiltTypeCFace(
    val bytes: ByteArray,
    val dataCount: Int,
    val blobCount: Int,
    val width: Int,
    val height: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BuiltTypeCFace) return false
        return dataCount == other.dataCount
            && blobCount == other.blobCount
            && width == other.width
            && height == other.height
            && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + dataCount
        result = 31 * result + blobCount
        result = 31 * result + width
        result = 31 * result + height
        return result
    }
}

class TypeCFaceBudgetException(message: String) : IllegalStateException(message)

/**
 * Low-level binary builder for MoYoung / Da Fit Type C watch face `.bin` files.
 */
class TypeCFaceBuilder(
    bgBitmap: Bitmap,
    previewBitmap: Bitmap,
    private val faceNumber: Int = DEFAULT_FACE_NUMBER,
    private val fileId: Int = MoyoungConstants.TYPE_C_FILE_ID,
) {
    val background: Bitmap = toOpaqueArgbBitmap(bgBitmap)
    private val preview: Bitmap = toOpaqueArgbBitmap(previewBitmap)
    private val elements = ArrayList<TypeCFaceElement>()
    private val blobs = ArrayList<ByteArray>()
    private val blobSetCache = HashMap<BlobSetKey, Int>()

    init {
        blobs.add(encodeBlob(background, compress = true))
        elements.add(
            TypeCFaceElement(
                type = MoyoungConstants.TYPE_C_ELEMENT_BACKGROUND,
                blobIndex = 0,
                x = 0,
                y = 0,
                width = background.width,
                height = background.height,
            )
        )
    }

    fun addBlobSet(
        images: List<Bitmap>,
        blendAtX: Int? = null,
        blendAtY: Int? = null,
        compress: Boolean = false,
        deduplicate: Boolean = true,
    ): Int {
        require(images.isNotEmpty()) { "Blob set must not be empty" }
        val encoded = ArrayList<ByteArray>(images.size)
        for (image in images) {
            val flattened = if (blendAtX != null && blendAtY != null) {
                compositeOnBackground(background, image, blendAtX, blendAtY)
            } else {
                toOpaqueArgbBitmap(image)
            }
            encoded.add(encodeBlob(flattened, compress = compress))
        }

        if (deduplicate) {
            val key = BlobSetKey(encoded)
            val existing = blobSetCache[key]
            if (existing != null) {
                return existing
            }
            if (blobs.size + encoded.size >= MoyoungConstants.TYPE_C_MAX_BLOBS) {
                throw TypeCFaceBudgetException(
                    "Blob limit exceeded (${blobs.size + encoded.size + 1} > ${MoyoungConstants.TYPE_C_MAX_BLOBS})"
                )
            }
            val startIdx = blobs.size
            blobs.addAll(encoded)
            blobSetCache[key] = startIdx
            return startIdx
        }

        if (blobs.size + encoded.size >= MoyoungConstants.TYPE_C_MAX_BLOBS) {
            throw TypeCFaceBudgetException(
                "Blob limit exceeded (${blobs.size + encoded.size + 1} > ${MoyoungConstants.TYPE_C_MAX_BLOBS})"
            )
        }
        val startIdx = blobs.size
        blobs.addAll(encoded)
        return startIdx
    }

    fun addElement(
        type: Int,
        blobIndex: Int,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
    ) {
        if (elements.size >= MoyoungConstants.TYPE_C_MAX_ELEMENTS) {
            throw TypeCFaceBudgetException(
                "Element limit exceeded (${elements.size + 1} > ${MoyoungConstants.TYPE_C_MAX_ELEMENTS})"
            )
        }
        elements.add(TypeCFaceElement(type, blobIndex, x, y, width, height))
    }

    fun build(): BuiltTypeCFace {
        val previewBlob = encodeBlob(preview, compress = true)
        val totalBlobs = blobs.size + 1
        if (totalBlobs > MoyoungConstants.TYPE_C_MAX_BLOBS) {
            throw TypeCFaceBudgetException(
                "Blob limit exceeded ($totalBlobs > ${MoyoungConstants.TYPE_C_MAX_BLOBS})"
            )
        }
        if (elements.size > MoyoungConstants.TYPE_C_MAX_ELEMENTS) {
            throw TypeCFaceBudgetException(
                "Element limit exceeded (${elements.size} > ${MoyoungConstants.TYPE_C_MAX_ELEMENTS})"
            )
        }

        val payload = ByteArrayOutputStream()
        val offsets = IntArray(MoyoungConstants.TYPE_C_MAX_BLOBS)
        for (i in blobs.indices) {
            offsets[i] = payload.size()
            payload.write(blobs[i])
        }
        offsets[blobs.size] = payload.size()
        payload.write(previewBlob)

        val payloadBytes = payload.toByteArray()
        val output = ByteArray(MoyoungConstants.TYPE_C_HEADER_SIZE + payloadBytes.size)
        val header = ByteBuffer.wrap(output, 0, MoyoungConstants.TYPE_C_HEADER_SIZE)
            .order(ByteOrder.LITTLE_ENDIAN)

        header.put(0, fileId.toByte())
        header.put(1, elements.size.toByte())
        header.put(2, totalBlobs.toByte())
        header.putShort(3, faceNumber.toShort())

        var pos = ELEMENTS_OFFSET
        for ((type, blobIndex, x, y, width, height) in elements) {
            header.put(pos, type.toByte())
            header.put(pos + 1, blobIndex.toByte())
            header.putShort(pos + 2, x.toShort())
            header.putShort(pos + 4, y.toShort())
            header.putShort(pos + 6, width.toShort())
            header.putShort(pos + 8, height.toShort())
            pos += ELEMENT_SIZE
        }

        for (i in 0 until MoyoungConstants.TYPE_C_MAX_BLOBS) {
            header.putInt(OFFSETS_OFFSET + i * 4, offsets[i])
        }
        // Bytes 1400..1899 (sizes[250] u16) remain zero for non-animated elements.

        System.arraycopy(
            payloadBytes,
            0,
            output,
            MoyoungConstants.TYPE_C_HEADER_SIZE,
            payloadBytes.size,
        )

        return BuiltTypeCFace(
            bytes = output,
            dataCount = elements.size,
            blobCount = totalBlobs,
            width = background.width,
            height = background.height,
        )
    }

    private class BlobSetKey(private val blobs: List<ByteArray>) {
        private val hash: Int = blobs.fold(1) { acc, bytes -> 31 * acc + bytes.contentHashCode() }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is BlobSetKey || blobs.size != other.blobs.size) return false
            for (i in blobs.indices) {
                if (!blobs[i].contentEquals(other.blobs[i])) return false
            }
            return true
        }

        override fun hashCode(): Int = hash
    }

    companion object {
        const val DEFAULT_FACE_NUMBER = 50101
        private const val ELEMENTS_OFFSET = 5
        private const val ELEMENT_SIZE = 10
        private const val OFFSETS_OFFSET = 400
        private const val RLE_MAGIC_0 = 0x08
        private const val RLE_MAGIC_1 = 0x21
        private const val MAX_RLE_SIZE = 65535

        fun toOpaqueArgbBitmap(source: Bitmap): Bitmap {
            val readable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && source.config == Bitmap.Config.HARDWARE) {
                source.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                source
            }
            if (readable.config == Bitmap.Config.ARGB_8888 && !readable.hasAlpha()) {
                return readable
            }
            val w = readable.width
            val h = readable.height
            val pixels = IntArray(w * h)
            readable.getPixels(pixels, 0, w, 0, 0, w, h)
            var hasTransparency = false
            for (i in pixels.indices) {
                val p = pixels[i]
                val a = (p ushr 24) and 0xFF
                if (a == 255) continue
                hasTransparency = true
                if (a == 0) {
                    pixels[i] = Color.BLACK
                } else {
                    val r = (((p ushr 16) and 0xFF) * a + 127) / 255
                    val g = (((p ushr 8) and 0xFF) * a + 127) / 255
                    val b = ((p and 0xFF) * a + 127) / 255
                    pixels[i] = Color.rgb(r, g, b)
                }
            }
            if (!hasTransparency && readable.config == Bitmap.Config.ARGB_8888) {
                return readable
            }
            val out = createBitmap(w, h)
            out.setHasAlpha(false)
            out.setPixels(pixels, 0, w, 0, 0, w, h)
            return out
        }

        fun compositeOnBackground(bg: Bitmap, overlay: Bitmap, x: Int, y: Int): Bitmap {
            val w = overlay.width.coerceAtLeast(1)
            val h = overlay.height.coerceAtLeast(1)
            val cropX = x.coerceIn(0, (bg.width - w).coerceAtLeast(0))
            val cropY = y.coerceIn(0, (bg.height - h).coerceAtLeast(0))
            val srcW = w.coerceAtMost(bg.width - cropX)
            val srcH = h.coerceAtMost(bg.height - cropY)

            val bgPixels = IntArray(w * h) { Color.BLACK }
            if (srcW > 0 && srcH > 0) {
                bg.getPixels(bgPixels, 0, w, cropX, cropY, srcW, srcH)
            }

            val fgPixels = IntArray(w * h)
            if (overlay.width >= w && overlay.height >= h) {
                overlay.getPixels(fgPixels, 0, w, 0, 0, w, h)
            }

            for (i in bgPixels.indices) {
                val fg = fgPixels[i]
                val a = (fg ushr 24) and 0xFF
                if (a == 0) {
                    bgPixels[i] = bgPixels[i] or (0xFF shl 24)
                } else if (a == 255) {
                    bgPixels[i] = fg
                } else {
                    val bgPx = bgPixels[i]
                    val invA = 255 - a
                    val r = (((fg ushr 16) and 0xFF) * a + ((bgPx ushr 16) and 0xFF) * invA + 127) / 255
                    val g = (((fg ushr 8) and 0xFF) * a + ((bgPx ushr 8) and 0xFF) * invA + 127) / 255
                    val b = ((fg and 0xFF) * a + (bgPx and 0xFF) * invA + 127) / 255
                    bgPixels[i] = Color.rgb(r, g, b)
                }
            }

            val out = createBitmap(w, h)
            out.setHasAlpha(false)
            out.setPixels(bgPixels, 0, w, 0, 0, w, h)
            return out
        }

        fun bitmapToRgb565Be(bitmap: Bitmap): ByteArray {
            val readable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                bitmap
            }
            val w = readable.width
            val h = readable.height
            val pixels = IntArray(w * h)
            readable.getPixels(pixels, 0, w, 0, 0, w, h)
            val out = ByteArray(w * h * 2)
            var outIdx = 0
            for (argb in pixels) {
                val r = (argb shr 16) and 0xFF
                val g = (argb shr 8) and 0xFF
                val b = argb and 0xFF
                val v = ((r and 0xF8) shl 8) or ((g and 0xFC) shl 3) or ((b and 0xF8) shr 3)
                out[outIdx++] = (v shr 8).toByte()
                out[outIdx++] = (v and 0xFF).toByte()
            }
            return out
        }

        fun encodeRleLine(raw: ByteArray, width: Int, height: Int): ByteArray? {
            if (width <= 0 || height <= 0 || raw.size != width * height * 2) {
                return null
            }
            val lineHeaderSize = 2 + 2 * height
            var offset = lineHeaderSize
            if (offset > MAX_RLE_SIZE) {
                return null
            }

            val lineEnds = IntArray(height)
            val body = ByteArrayOutputStream()
            val rowBytes = width * 2

            for (y in 0 until height) {
                val rowStart = y * rowBytes
                var prevHi = raw[rowStart]
                var prevLo = raw[rowStart + 1]
                var run = 1

                for (x in 1 until width) {
                    val idx = rowStart + x * 2
                    val curHi = raw[idx]
                    val curLo = raw[idx + 1]
                    if (curHi == prevHi && curLo == prevLo && run > 0) {
                        run++
                        if (run == 255) {
                            body.write(prevHi.toInt() and 0xFF)
                            body.write(prevLo.toInt() and 0xFF)
                            body.write(255)
                            offset += 3
                            run = 0
                        }
                    } else {
                        if (run > 0) {
                            body.write(prevHi.toInt() and 0xFF)
                            body.write(prevLo.toInt() and 0xFF)
                            body.write(run)
                            offset += 3
                        }
                        prevHi = curHi
                        prevLo = curLo
                        run = 1
                    }
                }
                if (run > 0) {
                    body.write(prevHi.toInt() and 0xFF)
                    body.write(prevLo.toInt() and 0xFF)
                    body.write(run)
                    offset += 3
                }
                if (offset > MAX_RLE_SIZE) {
                    return null
                }
                lineEnds[y] = offset
            }

            if (offset >= raw.size) {
                return null
            }

            val out = ByteArray(offset)
            out[0] = RLE_MAGIC_0.toByte()
            out[1] = RLE_MAGIC_1.toByte()
            for (y in 0 until height) {
                val end = lineEnds[y]
                out[2 + y * 2] = (end and 0xFF).toByte()
                out[2 + y * 2 + 1] = ((end shr 8) and 0xFF).toByte()
            }
            val bodyBytes = body.toByteArray()
            System.arraycopy(bodyBytes, 0, out, lineHeaderSize, bodyBytes.size)
            return out
        }

        fun encodeBlob(bitmap: Bitmap, compress: Boolean = false): ByteArray {
            val raw = bitmapToRgb565Be(bitmap)
            if (compress) {
                val rle = encodeRleLine(raw, bitmap.width, bitmap.height)
                if (rle != null) {
                    return rle
                }
            }
            return raw
        }
    }
}
