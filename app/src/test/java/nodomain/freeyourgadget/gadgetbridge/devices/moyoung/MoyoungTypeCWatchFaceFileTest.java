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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import nodomain.freeyourgadget.gadgetbridge.test.TestBase;

public class MoyoungTypeCWatchFaceFileTest extends TestBase {
    private static byte[] buildTypeCFace(
            final int fileId,
            final int faceNumber,
            final int bgWidth,
            final int bgHeight,
            final byte[] previewBlob
    ) {
        final byte[] bgBlob = new byte[bgWidth * bgHeight * 2];
        final int payloadLen = bgBlob.length + previewBlob.length;
        final byte[] result = new byte[MoyoungConstants.TYPE_C_HEADER_SIZE + payloadLen];

        final ByteBuffer header = ByteBuffer.wrap(result, 0, MoyoungConstants.TYPE_C_HEADER_SIZE);
        header.order(ByteOrder.LITTLE_ENDIAN);
        header.put(0, (byte) fileId);
        header.put(1, (byte) 1); // dataCount = 1 (BACKGROUND)
        header.put(2, (byte) 2); // blobCount = 2 (bg + preview)
        header.putShort(3, (short) faceNumber);

        // Element 0: BACKGROUND at (0, 0, bgWidth, bgHeight)
        header.put(5, (byte) MoyoungConstants.TYPE_C_ELEMENT_BACKGROUND);
        header.put(6, (byte) 0); // blob_idx = 0
        header.putShort(7, (short) 0);
        header.putShort(9, (short) 0);
        header.putShort(11, (short) bgWidth);
        header.putShort(13, (short) bgHeight);

        // Offsets relative to 1900
        header.putInt(400, 0);
        header.putInt(404, bgBlob.length);

        System.arraycopy(bgBlob, 0, result, MoyoungConstants.TYPE_C_HEADER_SIZE, bgBlob.length);
        System.arraycopy(previewBlob, 0, result, MoyoungConstants.TYPE_C_HEADER_SIZE + bgBlob.length, previewBlob.length);
        return result;
    }

    private static byte[] buildRleLineBlob(final int width, final int height, final int rgb565Be) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x08);
        out.write(0x21);

        final int headerLen = 2 + 2 * height;
        final int bytesPerRow = 3; // single run <= 255 pixels when width <= 255
        for (int y = 0; y < height; y++) {
            final int lineEnd = headerLen + (y + 1) * bytesPerRow;
            out.write(lineEnd & 0xFF);
            out.write((lineEnd >> 8) & 0xFF);
        }
        final int hi = (rgb565Be >> 8) & 0xFF;
        final int lo = rgb565Be & 0xFF;
        for (int y = 0; y < height; y++) {
            out.write(hi);
            out.write(lo);
            out.write(width);
        }
        return out.toByteArray();
    }

    @Test
    public void parsesValidTypeCFaceWithRawPreview() {
        final int previewW = 140;
        final int previewH = 163;
        final byte[] previewBlob = new byte[previewW * previewH * 2];
        // Pure red RGB565 = 0xF800 (big-endian)
        for (int i = 0; i < previewBlob.length; i += 2) {
            previewBlob[i] = (byte) 0xF8;
            previewBlob[i + 1] = 0x00;
        }

        final byte[] bin = buildTypeCFace(0x81, 50101, 240, 280, previewBlob);
        final MoyoungTypeCWatchFaceFile file = new MoyoungTypeCWatchFaceFile(bin);

        assertTrue(file.isValid());
        assertEquals(0x81, file.getFileId());
        assertEquals(1, file.getDataCount());
        assertEquals(2, file.getBlobCount());
        assertEquals(50101, file.getFaceNumber());
        assertEquals(240, file.getWidth());
        assertEquals(280, file.getHeight());

        final Bitmap preview = file.decodePreview(previewW, previewH);
        assertNotNull(preview);
        assertEquals(previewW, preview.getWidth());
        assertEquals(previewH, preview.getHeight());
        assertEquals(0xFFFF0000, preview.getPixel(0, 0));
        assertEquals(0xFFFF0000, preview.getPixel(previewW - 1, previewH - 1));
        assertEquals(bin.length, file.getSize());
        file.unsetBytes();
        assertEquals(bin.length, file.getSize());
    }

    @Test
    public void decodesRleLineCompressedPreview() {
        final int previewW = 140;
        final int previewH = 163;
        // Pure green RGB565 = 0x07E0
        final byte[] rleBlob = buildRleLineBlob(previewW, previewH, 0x07E0);

        final byte[] bin = buildTypeCFace(0x81, 50102, 240, 280, rleBlob);
        final MoyoungTypeCWatchFaceFile file = new MoyoungTypeCWatchFaceFile(bin);

        assertTrue(file.isValid());
        final Bitmap preview = file.decodePreview(previewW, previewH);
        assertNotNull(preview);
        assertEquals(previewW, preview.getWidth());
        assertEquals(previewH, preview.getHeight());
        assertEquals(0xFF00FF00, preview.getPixel(0, 0));
        assertEquals(0xFF00FF00, preview.getPixel(previewW - 1, previewH - 1));
    }

    @Test
    public void rejectsInvalidHeaders() {
        assertFalse(new MoyoungTypeCWatchFaceFile((byte[]) null).isValid());
        assertFalse(new MoyoungTypeCWatchFaceFile(new byte[1900]).isValid());

        final byte[] wrongFileId = buildTypeCFace(0x82, 1, 240, 280, new byte[140 * 163 * 2]);
        assertFalse(new MoyoungTypeCWatchFaceFile(wrongFileId).isValid());

        final byte[] badOffset = buildTypeCFace(0x81, 1, 240, 280, new byte[140 * 163 * 2]);
        ByteBuffer.wrap(badOffset).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(400, 200)
                .putInt(404, 100); // ends before start
        assertFalse(new MoyoungTypeCWatchFaceFile(badOffset).isValid());

        final byte[] missingBg = buildTypeCFace(0x81, 1, 240, 280, new byte[140 * 163 * 2]);
        missingBg[5] = 0x40; // TIME_H1 instead of BACKGROUND
        assertFalse(new MoyoungTypeCWatchFaceFile(missingBg).isValid());
    }

    @Test
    public void returnsNullWhenPreviewBlobDoesNotMatchDimensions() {
        final byte[] bin = buildTypeCFace(0x81, 50103, 240, 280, new byte[10]);
        final MoyoungTypeCWatchFaceFile file = new MoyoungTypeCWatchFaceFile(bin);

        assertTrue(file.isValid());
        assertNull(file.decodePreview(140, 163));
    }

    @Test
    public void computesMoYoungCrc16WithFeeaInitAnd1021Poly() {
        assertEquals(0xFEEA, MoyoungTypeCWatchFaceFile.calculateCrc16(new byte[0]));
        assertEquals(0xE4D1, MoyoungTypeCWatchFaceFile.calculateCrc16(new byte[]{0x00}));
        assertEquals(0xB798, MoyoungTypeCWatchFaceFile.calculateCrc16("123456789".getBytes()));
    }
}
