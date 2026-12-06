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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;

import nodomain.freeyourgadget.gadgetbridge.devices.moyoung.settings.MoyoungSettingWatchFaceLayout;
import nodomain.freeyourgadget.gadgetbridge.test.TestBase;

public class MoyoungSettingWatchFaceLayoutTest extends TestBase {
    private static final String SAMPLE_MD5_HEX = "178effb3b247afe46cfec5c5c877cf3d";

    private static MoyoungSettingWatchFaceLayout createSetting() {
        return new MoyoungSettingWatchFaceLayout(
                "WATCH_FACE_LAYOUT",
                MoyoungConstants.CMD_QUERY_WATCH_FACE_LAYOUT,
                MoyoungConstants.CMD_SET_WATCH_FACE_LAYOUT
        );
    }

    @Test
    public void decodesExtendedBsw016LayoutPacket() {
        // Real payload observed from BSW016 (MOY-GOJ3-2.3.3)
        final byte[] payload = {
                0x01, // timePosition = bottom
                0x01, // timeTopContent = date
                0x04, // timeBottomContent = steps
                (byte) 0xFF, (byte) 0xFF, // white RGB565
                0x01, 0x07, 0x08, 0x0E, 0x0F, 0x0F, 0x0B, 0x03,
                0x0B, 0x02, 0x04, 0x07, 0x0A, 0x0F, 0x0E, 0x04,
                0x06, 0x0C, 0x0F, 0x0E, 0x0C, 0x05, 0x0C, 0x05,
                0x0C, 0x08, 0x07, 0x07, 0x0C, 0x0F, 0x03, 0x0D,
                0x00, (byte) 0xF0, // width = 240
                0x00, (byte) 0x8C, // thumbWidth = 140
                0x01, 0x18,        // height = 280
                0x00, (byte) 0xA3, // thumbHeight = 163
                0x00               // compressionType = 0
        };

        final MoyoungSettingWatchFaceLayout.WatchFaceLayout layout = createSetting().decode(payload);

        assertEquals(MoyoungSettingWatchFaceLayout.TIME_POSITION_BOTTOM, layout.timePosition);
        assertEquals(MoyoungSettingWatchFaceLayout.CONTENT_DATE, layout.timeTopContent);
        assertEquals(MoyoungSettingWatchFaceLayout.CONTENT_STEPS, layout.timeBottomContent);
        assertEquals(0xFFFF, layout.textColorRgb565);
        assertEquals(SAMPLE_MD5_HEX, MoyoungSettingWatchFaceLayout.md5BytesToHex(layout.backgroundPictureMd5));
        assertEquals(240, layout.width);
        assertEquals(140, layout.thumbWidth);
        assertEquals(280, layout.height);
        assertEquals(163, layout.thumbHeight);
        assertEquals(0, layout.compressionType);
    }

    @Test
    public void encodes37ByteLayoutPacketPreservingMd5() {
        final byte[] md5 = MoyoungSettingWatchFaceLayout.hexToMd5Bytes(SAMPLE_MD5_HEX);
        final MoyoungSettingWatchFaceLayout.WatchFaceLayout layout =
                new MoyoungSettingWatchFaceLayout.WatchFaceLayout(
                        MoyoungSettingWatchFaceLayout.TIME_POSITION_TOP,
                        MoyoungSettingWatchFaceLayout.CONTENT_DATE,
                        MoyoungSettingWatchFaceLayout.CONTENT_HEART_RATE,
                        0x07FF,
                        md5
                );

        final byte[] encoded = createSetting().encode(layout);

        assertEquals(37, encoded.length);
        assertEquals(0x00, encoded[0]);
        assertEquals(0x01, encoded[1]);
        assertEquals(0x03, encoded[2]);
        assertEquals((byte) 0x07, encoded[3]);
        assertEquals((byte) 0xFF, encoded[4]);
        assertArrayEquals(md5, Arrays.copyOfRange(encoded, 5, 37));

        final MoyoungSettingWatchFaceLayout.WatchFaceLayout roundTripped = createSetting().decode(encoded);
        assertEquals(MoyoungSettingWatchFaceLayout.TIME_POSITION_TOP, roundTripped.timePosition);
        assertEquals(MoyoungSettingWatchFaceLayout.CONTENT_DATE, roundTripped.timeTopContent);
        assertEquals(MoyoungSettingWatchFaceLayout.CONTENT_HEART_RATE, roundTripped.timeBottomContent);
        assertEquals(0x07FF, roundTripped.textColorRgb565);
        assertEquals(SAMPLE_MD5_HEX, MoyoungSettingWatchFaceLayout.md5BytesToHex(roundTripped.backgroundPictureMd5));
    }

    @Test
    public void convertsArgbAndRgb565Colors() {
        assertEquals(0xFFFF, MoyoungSettingWatchFaceLayout.argbToRgb565(0xFFFFFFFF));
        assertEquals(0x0000, MoyoungSettingWatchFaceLayout.argbToRgb565(0xFF000000));
        assertEquals(0xF800, MoyoungSettingWatchFaceLayout.argbToRgb565(0xFFFF0000));
        assertEquals(0x07E0, MoyoungSettingWatchFaceLayout.argbToRgb565(0xFF00FF00));
        assertEquals(0x001F, MoyoungSettingWatchFaceLayout.argbToRgb565(0xFF0000FF));
        assertEquals(0x07FF, MoyoungSettingWatchFaceLayout.argbToRgb565(0xFF00FFFF));

        assertEquals(0xFFFFFFFF, MoyoungSettingWatchFaceLayout.rgb565ToArgb(0xFFFF));
        assertEquals(0xFF000000, MoyoungSettingWatchFaceLayout.rgb565ToArgb(0x0000));
        assertEquals(0xFFFF0000, MoyoungSettingWatchFaceLayout.rgb565ToArgb(0xF800));
        assertEquals(0xFF00FF00, MoyoungSettingWatchFaceLayout.rgb565ToArgb(0x07E0));
        assertEquals(0xFF0000FF, MoyoungSettingWatchFaceLayout.rgb565ToArgb(0x001F));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsShortPayload() {
        createSetting().decode(new byte[36]);
    }
}
