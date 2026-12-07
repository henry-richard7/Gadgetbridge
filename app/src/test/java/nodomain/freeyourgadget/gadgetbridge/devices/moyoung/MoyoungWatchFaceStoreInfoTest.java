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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import org.junit.Before;
import org.junit.Test;
import org.robolectric.shadows.ShadowLooper;

import java.util.concurrent.atomic.AtomicInteger;

import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.service.devices.moyoung.MoyoungDeviceSupport;
import nodomain.freeyourgadget.gadgetbridge.service.devices.moyoung.MoyoungPacketOut;
import nodomain.freeyourgadget.gadgetbridge.test.TestBase;

public class MoyoungWatchFaceStoreInfoTest extends TestBase {
    private GBDevice device;
    private MoyoungDeviceSupport support;
    private BluetoothGattCharacteristic dataIn;

    @Before
    public void setUpSupport() {
        device = createDummyGDevice("00:00:00:00:00:03");
        support = new MoyoungDeviceSupport();
        final BluetoothManager manager = (BluetoothManager) getContext().getSystemService(Context.BLUETOOTH_SERVICE);
        support.setContext(device, manager.getAdapter(), getContext());
        dataIn = new BluetoothGattCharacteristic(
                MoyoungConstants.UUID_CHARACTERISTIC_DATA_IN,
                BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                BluetoothGattCharacteristic.PERMISSION_READ
        );
    }

    @Test
    public void parseSupportWatchFace_bsw016Sample() {
        final MoyoungWatchFaceStoreInfo.SupportWatchFaceReply reply =
                MoyoungWatchFaceStoreInfo.parseSupportWatchFace(new byte[]{0x5A, 0x36, 0x21});
        assertNotNull(reply);
        assertEquals(0x5A36, reply.displayedFaceId);
        assertArrayEquals(new int[]{33}, reply.templateIds);
        assertEquals("33", reply.getTplsCsv());
    }

    @Test
    public void parseSupportWatchFace_multipleTemplates() {
        final MoyoungWatchFaceStoreInfo.SupportWatchFaceReply reply =
                MoyoungWatchFaceStoreInfo.parseSupportWatchFace(new byte[]{0x00, 0x05, 0x21, 0x0A, (byte) 0x80});
        assertNotNull(reply);
        assertEquals(5, reply.displayedFaceId);
        assertArrayEquals(new int[]{33, 10, 128}, reply.templateIds);
        assertEquals("33,10,128", reply.getTplsCsv());
    }

    @Test
    public void parseSupportWatchFace_noTemplates() {
        final MoyoungWatchFaceStoreInfo.SupportWatchFaceReply reply =
                MoyoungWatchFaceStoreInfo.parseSupportWatchFace(new byte[]{0x12, 0x34});
        assertNotNull(reply);
        assertEquals(0x1234, reply.displayedFaceId);
        assertEquals(0, reply.templateIds.length);
        assertEquals("", reply.getTplsCsv());
    }

    @Test
    public void parseSupportWatchFace_shortOrNull() {
        for (final byte[] invalid : new byte[][]{null, new byte[0], new byte[]{0x01}}) {
            assertNull(MoyoungWatchFaceStoreInfo.parseSupportWatchFace(invalid));
        }
    }

    @Test
    public void decodeFreeStorageKb_storageA() {
        // 0x00100000 = 1,048,576 bytes = 1024 KiB (LE: 00 00 10 00)
        final Long kb = MoyoungWatchFaceStoreInfo.decodeFreeStorageKb(
                MoyoungConstants.CMD_QUERY_STORAGE_A,
                new byte[]{0x08, 0x00, 0x00, 0x10, 0x00}
        );
        assertEquals(Long.valueOf(1024L), kb);
    }

    @Test
    public void decodeFreeStorageKb_storageB_06() {
        assertEquals(
                Long.valueOf(512L),
                MoyoungWatchFaceStoreInfo.decodeFreeStorageKb(
                        MoyoungConstants.CMD_QUERY_STORAGE_B,
                        new byte[]{0x06, 0x00, 0x02, 0x00, 0x00}
                )
        );
        assertEquals(
                Long.valueOf(1L),
                MoyoungWatchFaceStoreInfo.decodeFreeStorageKb(
                        MoyoungConstants.CMD_QUERY_STORAGE_B,
                        new byte[]{0x06, 0x00, 0x00, 0x00, 0x00}
                )
        );
    }

    @Test
    public void decodeFreeStorageKb_storageB_0a03() {
        // 300 KiB -> subtracts 20 -> 280 KiB (300 = 0x012C -> LE: 2C 01 00 00)
        assertEquals(
                Long.valueOf(280L),
                MoyoungWatchFaceStoreInfo.decodeFreeStorageKb(
                        MoyoungConstants.CMD_QUERY_STORAGE_B,
                        new byte[]{0x0A, 0x03, 0x2C, 0x01, 0x00, 0x00}
                )
        );
        // 20 KiB -> <= 20 -> unchanged 20 KiB
        assertEquals(
                Long.valueOf(20L),
                MoyoungWatchFaceStoreInfo.decodeFreeStorageKb(
                        MoyoungConstants.CMD_QUERY_STORAGE_B,
                        new byte[]{0x0A, 0x03, 0x14, 0x00, 0x00, 0x00}
                )
        );
    }

    @Test
    public void decodeFreeStorageKb_unmatched() {
        assertNull(MoyoungWatchFaceStoreInfo.decodeFreeStorageKb(MoyoungConstants.CMD_QUERY_STORAGE_A, null));
        assertNull(MoyoungWatchFaceStoreInfo.decodeFreeStorageKb(MoyoungConstants.CMD_QUERY_STORAGE_A, new byte[]{0x09, 0, 0, 0, 0}));
        assertNull(MoyoungWatchFaceStoreInfo.decodeFreeStorageKb(MoyoungConstants.CMD_QUERY_STORAGE_B, new byte[]{0x0A, 0x02, 0, 0, 0, 0}));
        assertNull(MoyoungWatchFaceStoreInfo.decodeFreeStorageKb(MoyoungConstants.CMD_QUERY_STORAGE_B, new byte[]{0x06, 0, 0, 0}));
    }

    @Test
    public void deviceSupport_handlesStorePacketsAndUpdatesExtras() {
        final AtomicInteger updates = new AtomicInteger(0);
        final BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(final Context context, final Intent intent) {
                updates.incrementAndGet();
            }
        };
        final LocalBroadcastManager broadcasts = LocalBroadcastManager.getInstance(getContext());
        broadcasts.registerReceiver(receiver, new IntentFilter(GBDevice.ACTION_DEVICE_CHANGED));

        try {
            final byte[] tplsPacket = MoyoungPacketOut.buildPacket(
                    20, MoyoungConstants.CMD_QUERY_SUPPORT_WATCH_FACE, new byte[]{0x5A, 0x36, 0x21});
            assertTrue(support.onCharacteristicChanged(null, dataIn, tplsPacket));
            assertEquals("33", device.getExtraInfo(AbstractMoyoungDeviceCoordinator.EXTRA_WATCH_FACE_TPLS));
            assertEquals(0x5A36, device.getExtraInfo(AbstractMoyoungDeviceCoordinator.EXTRA_WATCH_FACE_DISPLAYED_ID));

            final byte[] storage512Kb = MoyoungPacketOut.buildPacket(
                    20, MoyoungConstants.CMD_QUERY_STORAGE_B, new byte[]{0x06, 0x00, 0x02, 0x00, 0x00});
            assertTrue(support.onCharacteristicChanged(null, dataIn, storage512Kb));
            assertEquals(512L * 1024L, device.getExtraInfo(AbstractMoyoungDeviceCoordinator.EXTRA_WATCH_FACE_MAX_SIZE));

            final byte[] storage1024Kb = MoyoungPacketOut.buildPacket(
                    20, MoyoungConstants.CMD_QUERY_STORAGE_A, new byte[]{0x08, 0x00, 0x00, 0x10, 0x00});
            assertTrue(support.onCharacteristicChanged(null, dataIn, storage1024Kb));
            assertEquals(1024L * 1024L, device.getExtraInfo(AbstractMoyoungDeviceCoordinator.EXTRA_WATCH_FACE_MAX_SIZE));

            // Smaller reply should not shrink the discovered maximum
            final byte[] storage280Kb = MoyoungPacketOut.buildPacket(
                    20, MoyoungConstants.CMD_QUERY_STORAGE_B, new byte[]{0x0A, 0x03, 0x2C, 0x01, 0x00, 0x00});
            assertTrue(support.onCharacteristicChanged(null, dataIn, storage280Kb));
            assertEquals(1024L * 1024L, device.getExtraInfo(AbstractMoyoungDeviceCoordinator.EXTRA_WATCH_FACE_MAX_SIZE));

            ShadowLooper.shadowMainLooper().idle();
            assertEquals(4, updates.get());
        } finally {
            broadcasts.unregisterReceiver(receiver);
        }
    }
}
