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
package nodomain.freeyourgadget.gadgetbridge.devices.moyoung;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import nodomain.freeyourgadget.gadgetbridge.util.FileUtils;
import nodomain.freeyourgadget.gadgetbridge.util.UriHelper;

/**
 * Parser and validator for MoYoung / Da Fit Type C watch face binaries (e.g. BSW016 Tpls 33).
 */
public class MoyoungTypeCWatchFaceFile {
    private static final Logger LOG = LoggerFactory.getLogger(MoyoungTypeCWatchFaceFile.class);

    private static final int MAX_FILE_SIZE = 4 * 1024 * 1024;
    private static final int ELEMENTS_OFFSET = 5;
    private static final int ELEMENT_SIZE = 10;
    private static final int OFFSETS_OFFSET = 400;
    private static final int RLE_MAGIC_0 = 0x08;
    private static final int RLE_MAGIC_1 = 0x21;

    private byte[] bytes;
    private int size;
    private boolean valid;
    private int fileId;
    private int dataCount;
    private int blobCount;
    private int faceNumber;
    private int width;
    private int height;
    private int crc16;
    private final int[] blobOffsets = new int[MoyoungConstants.TYPE_C_MAX_BLOBS];

    public MoyoungTypeCWatchFaceFile(@NonNull final Uri uri, @NonNull final Context context) {
        this.bytes = readUri(uri, context);
        parse();
    }

    public MoyoungTypeCWatchFaceFile(@Nullable final byte[] bytes) {
        this.bytes = bytes;
        parse();
    }

    @Nullable
    private static byte[] readUri(@NonNull final Uri uri, @NonNull final Context context) {
        final UriHelper uriHelper;
        try {
            uriHelper = UriHelper.get(uri, context);
        } catch (final IOException e) {
            LOG.error("Failed to open {}", uri, e);
            return null;
        }

        if (uriHelper.getFileSize() > MAX_FILE_SIZE) {
            LOG.warn("{} exceeds max Type C watch face size ({} bytes)", uri, MAX_FILE_SIZE);
            return null;
        }

        try (InputStream in = new BufferedInputStream(uriHelper.openInputStream())) {
            return FileUtils.readAll(in, MAX_FILE_SIZE);
        } catch (final IOException e) {
            LOG.error("Failed to read {}", uri, e);
            return null;
        }
    }

    private void parse() {
        if (bytes == null || bytes.length <= MoyoungConstants.TYPE_C_HEADER_SIZE) {
            return;
        }

        final ByteBuffer header = ByteBuffer.wrap(bytes, 0, MoyoungConstants.TYPE_C_HEADER_SIZE);
        header.order(ByteOrder.LITTLE_ENDIAN);

        fileId = header.get(0) & 0xFF;
        dataCount = header.get(1) & 0xFF;
        blobCount = header.get(2) & 0xFF;
        faceNumber = header.getShort(3) & 0xFFFF;

        if (fileId != MoyoungConstants.TYPE_C_FILE_ID) {
            return;
        }
        if (dataCount < 1 || dataCount > MoyoungConstants.TYPE_C_MAX_ELEMENTS) {
            return;
        }
        if (blobCount < 1 || blobCount > MoyoungConstants.TYPE_C_MAX_BLOBS) {
            return;
        }

        int bgWidth = 0;
        int bgHeight = 0;
        for (int i = 0; i < dataCount; i++) {
            final int pos = ELEMENTS_OFFSET + i * ELEMENT_SIZE;
            final int elementType = header.get(pos) & 0xFF;
            final int blobIdx = header.get(pos + 1) & 0xFF;
            final int elWidth = header.getShort(pos + 6) & 0xFFFF;
            final int elHeight = header.getShort(pos + 8) & 0xFFFF;

            if (blobIdx >= blobCount) {
                return;
            }
            if (elementType == MoyoungConstants.TYPE_C_ELEMENT_BACKGROUND) {
                bgWidth = elWidth;
                bgHeight = elHeight;
            }
        }

        if (bgWidth <= 0 || bgHeight <= 0) {
            return;
        }

        final int payloadLength = bytes.length - MoyoungConstants.TYPE_C_HEADER_SIZE;
        for (int i = 0; i < blobCount; i++) {
            final long offset = Integer.toUnsignedLong(header.getInt(OFFSETS_OFFSET + i * 4));
            if (offset > payloadLength) {
                return;
            }
            blobOffsets[i] = (int) offset;
        }

        for (int i = 0; i < blobCount; i++) {
            final int start = blobOffsets[i];
            final int end = (i + 1 < blobCount) ? blobOffsets[i + 1] : payloadLength;
            if (end <= start || end > payloadLength) {
                return;
            }
        }

        this.size = bytes.length;
        this.width = bgWidth;
        this.height = bgHeight;
        this.crc16 = calculateCrc16(bytes);
        this.valid = true;
    }

    public boolean isValid() {
        return valid;
    }

    public byte[] getBytes() {
        return bytes;
    }

    public void unsetBytes() {
        this.bytes = null;
    }

    public int getSize() {
        return size;
    }

    public int getFileId() {
        return fileId;
    }

    public int getDataCount() {
        return dataCount;
    }

    public int getBlobCount() {
        return blobCount;
    }

    public int getFaceNumber() {
        return faceNumber;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public int getCrc16() {
        return crc16;
    }

    @Nullable
    public Bitmap decodePreview(final int previewWidth, final int previewHeight) {
        if (!valid || bytes == null || previewWidth <= 0 || previewHeight <= 0 || blobCount < 1) {
            return null;
        }
        final int previewStart = MoyoungConstants.TYPE_C_HEADER_SIZE + blobOffsets[blobCount - 1];
        final int previewLen = bytes.length - previewStart;
        if (previewLen <= 0) {
            return null;
        }
        try {
            return decodeRgb565Blob(bytes, previewStart, previewLen, previewWidth, previewHeight);
        } catch (final IllegalArgumentException e) {
            LOG.debug("Unable to decode Type C preview at {}x{}: {}", previewWidth, previewHeight, e.getMessage());
            return null;
        }
    }

    @NonNull
    public static Bitmap decodeRgb565Blob(
            @NonNull final byte[] data,
            final int offset,
            final int length,
            final int width,
            final int height
    ) {
        if (width <= 0 || height <= 0 || offset < 0 || length < 0 || offset + length > data.length) {
            throw new IllegalArgumentException("Invalid blob bounds");
        }

        final int[] pixels = new int[width * height];
        if (length >= 2 && (data[offset] & 0xFF) == RLE_MAGIC_0 && (data[offset + 1] & 0xFF) == RLE_MAGIC_1) {
            final int lineTableBytes = 2 + 2 * height;
            if (length < lineTableBytes) {
                throw new IllegalArgumentException("RLE blob too short for line table");
            }
            int srcRel = lineTableBytes;
            int dst = 0;
            for (int y = 0; y < height; y++) {
                final int lineEndRel = (data[offset + 2 + y * 2] & 0xFF)
                        | ((data[offset + 2 + y * 2 + 1] & 0xFF) << 8);
                if (lineEndRel < srcRel || lineEndRel > length) {
                    throw new IllegalArgumentException("Invalid RLE line end offset at row " + y);
                }
                int rowPixels = 0;
                while (srcRel < lineEndRel) {
                    if (srcRel + 3 > lineEndRel) {
                        throw new IllegalArgumentException("Truncated RLE run at row " + y);
                    }
                    final int hi = data[offset + srcRel] & 0xFF;
                    final int lo = data[offset + srcRel + 1] & 0xFF;
                    final int count = data[offset + srcRel + 2] & 0xFF;
                    srcRel += 3;
                    final int argb = rgb565BeToArgb((hi << 8) | lo);
                    for (int c = 0; c < count; c++) {
                        if (rowPixels >= width) {
                            throw new IllegalArgumentException("RLE row overflow at row " + y);
                        }
                        pixels[dst++] = argb;
                        rowPixels++;
                    }
                }
                if (rowPixels != width) {
                    throw new IllegalArgumentException("Row " + y + " decoded " + rowPixels + " pixels, expected " + width);
                }
            }
        } else {
            final int expectedBytes = width * height * 2;
            if (length < expectedBytes) {
                throw new IllegalArgumentException("Raw blob too short: " + length + " < " + expectedBytes);
            }
            for (int i = 0; i < pixels.length; i++) {
                final int hi = data[offset + i * 2] & 0xFF;
                final int lo = data[offset + i * 2 + 1] & 0xFF;
                pixels[i] = rgb565BeToArgb((hi << 8) | lo);
            }
        }

        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
    }

    private static int rgb565BeToArgb(final int rgb565) {
        int r = (rgb565 >> 8) & 0xF8;
        int g = (rgb565 >> 3) & 0xFC;
        int b = (rgb565 << 3) & 0xF8;
        r |= r >> 5;
        g |= g >> 6;
        b |= b >> 5;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /**
     * Jieli / MoYoung CRC16: poly 0x1021, init 0xFEEA, no reflection, no final XOR.
     */
    public static int calculateCrc16(@NonNull final byte[] data) {
        int crc = 0xFEEA;
        for (final byte value : data) {
            crc ^= (value & 0xFF) << 8;
            for (int i = 0; i < 8; i++) {
                if ((crc & 0x8000) != 0) {
                    crc = ((crc << 1) ^ 0x1021) & 0xFFFF;
                } else {
                    crc = (crc << 1) & 0xFFFF;
                }
            }
        }
        return crc;
    }
}
