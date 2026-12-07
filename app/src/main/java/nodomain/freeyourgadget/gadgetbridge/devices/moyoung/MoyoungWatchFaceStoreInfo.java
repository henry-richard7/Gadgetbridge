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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;

/**
 * Decoders for MoYoung / Da Fit BLE replies used to query the watch face store
 * ({@code CMD_QUERY_SUPPORT_WATCH_FACE} 0x84 and free storage queries 0x5A / 0xB7).
 */
public final class MoyoungWatchFaceStoreInfo {
    private MoyoungWatchFaceStoreInfo() {
    }

    public static final class SupportWatchFaceReply {
        public final int displayedFaceId;
        @NonNull
        public final int[] templateIds;

        public SupportWatchFaceReply(final int displayedFaceId, @NonNull final int[] templateIds) {
            this.displayedFaceId = displayedFaceId;
            this.templateIds = templateIds;
        }

        @NonNull
        public String getTplsCsv() {
            if (templateIds.length == 0) {
                return "";
            }
            final StringBuilder sb = new StringBuilder();
            boolean first = true;
            for (final int id : templateIds) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append(id);
            }
            return sb.toString();
        }

        @Override
        public boolean equals(final Object o) {
            if (this == o) return true;
            if (!(o instanceof SupportWatchFaceReply that)) return false;
            return displayedFaceId == that.displayedFaceId
                    && Arrays.equals(templateIds, that.templateIds);
        }

        @Override
        public int hashCode() {
            return 31 * displayedFaceId + Arrays.hashCode(templateIds);
        }
    }

    /**
     * Parses a {@link MoyoungConstants#CMD_QUERY_SUPPORT_WATCH_FACE} (0x84) reply payload.
     * Format: {@code [displayed_hi, displayed_lo, tpl_0, tpl_1, ...]}.
     */
    @Nullable
    public static SupportWatchFaceReply parseSupportWatchFace(@Nullable final byte[] payload) {
        if (payload == null || payload.length < 2) {
            return null;
        }
        final int displayedFaceId = ((payload[0] & 0xFF) << 8) | (payload[1] & 0xFF);
        final int[] templateIds = new int[payload.length - 2];
        Arrays.setAll(templateIds, i -> payload[2 + i] & 0xFF);
        return new SupportWatchFaceReply(displayedFaceId, templateIds);
    }

    /**
     * Decodes a free-storage reply from {@code 0x5A 08}, {@code 0xB7 06}, or {@code 0xB7 0A 03}
     * into kilobytes (KiB). Returns {@code null} if the packet does not match one of these replies.
     */
    @Nullable
    public static Long decodeFreeStorageKb(final byte packetType, @Nullable final byte[] payload) {
        if (payload == null) {
            return null;
        }
        if (packetType == MoyoungConstants.CMD_QUERY_STORAGE_A
                && payload.length >= 5
                && payload[0] == 0x08) {
            final long freeBytes = readU32Le(payload, 1);
            return freeBytes / 1024L;
        }
        if (packetType == MoyoungConstants.CMD_QUERY_STORAGE_B
                && payload.length >= 5
                && payload[0] == 0x06) {
            final long valueKb = readU32Le(payload, 1);
            return valueKb > 0 ? valueKb : 1L;
        }
        if (packetType == MoyoungConstants.CMD_QUERY_STORAGE_B
                && payload.length >= 6
                && payload[0] == 0x0A
                && payload[1] == 0x03) {
            long valueKb = readU32Le(payload, 2);
            if (valueKb > 20L) {
                valueKb -= 20L;
            }
            return valueKb;
        }
        return null;
    }

    private static long readU32Le(@NonNull final byte[] data, final int offset) {
        return (data[offset] & 0xFFL)
                | ((data[offset + 1] & 0xFFL) << 8)
                | ((data[offset + 2] & 0xFFL) << 16)
                | ((data[offset + 3] & 0xFFL) << 24);
    }
}
