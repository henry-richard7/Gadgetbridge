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
package nodomain.freeyourgadget.gadgetbridge.devices.moyoung.settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

public class MoyoungSettingWatchFaceLayout extends MoyoungSetting<MoyoungSettingWatchFaceLayout.WatchFaceLayout> {
    public static final int MD5_NIBBLE_LENGTH = 32;
    public static final int MIN_PAYLOAD_LENGTH = 5 + MD5_NIBBLE_LENGTH; // 37
    public static final int EXTENDED_PAYLOAD_LENGTH = MIN_PAYLOAD_LENGTH + 9; // 46

    public static final byte TIME_POSITION_TOP = 0;
    public static final byte TIME_POSITION_BOTTOM = 1;

    public static final byte CONTENT_NONE = 0;
    public static final byte CONTENT_DATE = 1;
    public static final byte CONTENT_SLEEP = 2;
    public static final byte CONTENT_HEART_RATE = 3;
    public static final byte CONTENT_STEPS = 4;

    public static final int DEFAULT_TEXT_COLOR_ARGB = 0xFFFFFFFF;
    public static final int DEFAULT_TEXT_COLOR_RGB565 = 0xFFFF;

    public static class WatchFaceLayout {
        public byte timePosition;
        public byte timeTopContent;
        public byte timeBottomContent;
        public int textColorRgb565;
        public byte[] backgroundPictureMd5;

        // Optional display metadata appended by V2 firmware (e.g. 240x280, 140x163 thumb)
        public int width;
        public int thumbWidth;
        public int height;
        public int thumbHeight;
        public int compressionType;

        public WatchFaceLayout() {
            this.backgroundPictureMd5 = new byte[MD5_NIBBLE_LENGTH];
        }

        public WatchFaceLayout(
                final byte timePosition,
                final byte timeTopContent,
                final byte timeBottomContent,
                final int textColorRgb565,
                @Nullable final byte[] backgroundPictureMd5
        ) {
            this.timePosition = timePosition;
            this.timeTopContent = timeTopContent;
            this.timeBottomContent = timeBottomContent;
            this.textColorRgb565 = textColorRgb565 & 0xFFFF;
            if (backgroundPictureMd5 == null) {
                this.backgroundPictureMd5 = new byte[MD5_NIBBLE_LENGTH];
            } else if (backgroundPictureMd5.length != MD5_NIBBLE_LENGTH) {
                throw new IllegalArgumentException("backgroundPictureMd5 must be " + MD5_NIBBLE_LENGTH + " bytes, got " + backgroundPictureMd5.length);
            } else {
                this.backgroundPictureMd5 = Arrays.copyOf(backgroundPictureMd5, MD5_NIBBLE_LENGTH);
            }
        }

        @NonNull
        @Override
        public String toString() {
            return "WatchFaceLayout{" +
                    "timePosition=" + timePosition +
                    ", timeTopContent=" + timeTopContent +
                    ", timeBottomContent=" + timeBottomContent +
                    ", textColorRgb565=0x" + String.format("%04X", textColorRgb565 & 0xFFFF) +
                    ", md5=" + md5BytesToHex(backgroundPictureMd5) +
                    ", width=" + width +
                    ", thumbWidth=" + thumbWidth +
                    ", height=" + height +
                    ", thumbHeight=" + thumbHeight +
                    ", compressionType=" + compressionType +
                    '}';
        }
    }

    public MoyoungSettingWatchFaceLayout(final String name, final byte cmdQuery, final byte cmdSet) {
        super(name, cmdQuery, cmdSet);
    }

    @Override
    public byte[] encode(final WatchFaceLayout value) {
        final ByteBuffer buffer = ByteBuffer.allocate(MIN_PAYLOAD_LENGTH);
        buffer.order(ByteOrder.BIG_ENDIAN);
        buffer.put(value.timePosition);
        buffer.put(value.timeTopContent);
        buffer.put(value.timeBottomContent);
        buffer.putShort((short) (value.textColorRgb565 & 0xFFFF));
        final byte[] md5 = value.backgroundPictureMd5 != null ? value.backgroundPictureMd5 : new byte[MD5_NIBBLE_LENGTH];
        if (md5.length != MD5_NIBBLE_LENGTH) {
            throw new IllegalArgumentException("backgroundPictureMd5 must be " + MD5_NIBBLE_LENGTH + " bytes, got " + md5.length);
        }
        buffer.put(md5);
        return buffer.array();
    }

    @Override
    public WatchFaceLayout decode(final byte[] data) {
        if (data == null || data.length < MIN_PAYLOAD_LENGTH) {
            throw new IllegalArgumentException("Wrong data length, should be at least " + MIN_PAYLOAD_LENGTH + ", was " + (data == null ? 0 : data.length));
        }
        final ByteBuffer buffer = ByteBuffer.wrap(data);
        buffer.order(ByteOrder.BIG_ENDIAN);
        final byte timePosition = buffer.get();
        final byte timeTopContent = buffer.get();
        final byte timeBottomContent = buffer.get();
        final int textColorRgb565 = buffer.getShort() & 0xFFFF;
        final byte[] md5 = new byte[MD5_NIBBLE_LENGTH];
        buffer.get(md5);

        final WatchFaceLayout layout = new WatchFaceLayout(
                timePosition,
                timeTopContent,
                timeBottomContent,
                textColorRgb565,
                md5
        );
        if (data.length >= EXTENDED_PAYLOAD_LENGTH) {
            layout.width = buffer.getShort() & 0xFFFF;
            layout.thumbWidth = buffer.getShort() & 0xFFFF;
            layout.height = buffer.getShort() & 0xFFFF;
            layout.thumbHeight = buffer.getShort() & 0xFFFF;
            layout.compressionType = buffer.get() & 0xFF;
        }
        return layout;
    }

    public static int argbToRgb565(final int argb) {
        final int r = (argb >> 16) & 0xFF;
        final int g = (argb >> 8) & 0xFF;
        final int b = argb & 0xFF;
        return ((r >> 3) << 11) | ((g >> 2) << 5) | (b >> 3);
    }

    public static int rgb565ToArgb(final int rgb565) {
        final int r5 = (rgb565 >> 11) & 0x1F;
        final int g6 = (rgb565 >> 5) & 0x3F;
        final int b5 = rgb565 & 0x1F;
        final int r = (r5 << 3) | (r5 >> 2);
        final int g = (g6 << 2) | (g6 >> 4);
        final int b = (b5 << 3) | (b5 >> 2);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    @NonNull
    public static String md5BytesToHex(@Nullable final byte[] md5Nibbles) {
        if (md5Nibbles == null || md5Nibbles.length != MD5_NIBBLE_LENGTH) {
            return "";
        }
        final char[] chars = new char[MD5_NIBBLE_LENGTH];
        for (int i = 0; i < MD5_NIBBLE_LENGTH; i++) {
            chars[i] = Character.forDigit(md5Nibbles[i] & 0x0F, 16);
        }
        return new String(chars);
    }

    @NonNull
    public static byte[] hexToMd5Bytes(@Nullable final String hex) {
        final byte[] result = new byte[MD5_NIBBLE_LENGTH];
        if (hex == null || hex.length() != MD5_NIBBLE_LENGTH) {
            return result;
        }
        for (int i = 0; i < MD5_NIBBLE_LENGTH; i++) {
            final int digit = Character.digit(hex.charAt(i), 16);
            if (digit < 0) {
                return new byte[MD5_NIBBLE_LENGTH];
            }
            result[i] = (byte) digit;
        }
        return result;
    }
}
