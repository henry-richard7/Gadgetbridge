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
package nodomain.freeyourgadget.gadgetbridge.service.devices.moyoung;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothProfile;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentMatchers;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import nodomain.freeyourgadget.gadgetbridge.devices.moyoung.MoyoungConstants;
import nodomain.freeyourgadget.gadgetbridge.devices.moyoung.MoyoungTypeCWatchFaceFile;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.service.btle.GattCallback;
import nodomain.freeyourgadget.gadgetbridge.service.btle.TransactionBuilder;
import nodomain.freeyourgadget.gadgetbridge.test.TestBase;

public class UploadWatchFaceOperationTest extends TestBase {
    private MoyoungDeviceSupport support;
    private GBDevice device;
    private BluetoothGattCharacteristic fee2;
    private BluetoothGattCharacteristic fee3;
    private BluetoothGattCharacteristic fee6;
    private List<RecordedTx> queuedTransactions;
    private Map<TransactionBuilder, RecordedTx> txByBuilder;

    private static final class ChunkWrite {
        final BluetoothGattCharacteristic characteristic;
        final byte[] data;
        final int requestedChunkLength;

        ChunkWrite(
                final BluetoothGattCharacteristic characteristic,
                final byte[] data,
                final int requestedChunkLength
        ) {
            this.characteristic = characteristic;
            this.data = data;
            this.requestedChunkLength = requestedChunkLength;
        }
    }

    private static final class RecordedTx {
        final String name;
        final List<byte[]> fee2Writes = new ArrayList<>();
        final List<ChunkWrite> chunkWrites = new ArrayList<>();
        final List<Integer> sleeps = new ArrayList<>();
        boolean callbackModified = false;
        GattCallback gattCallback = null;
        boolean queued = false;

        RecordedTx(final String name) {
            this.name = name;
        }
    }

    @Before
    public void setUp() throws IOException {
        device = createDummyGDevice("00:11:22:33:44:55");
        device.setState(GBDevice.State.INITIALIZED);

        support = mock(MoyoungDeviceSupport.class);
        queuedTransactions = new ArrayList<>();
        txByBuilder = new IdentityHashMap<>();

        fee2 = new BluetoothGattCharacteristic(
                MoyoungConstants.UUID_CHARACTERISTIC_DATA_OUT,
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                0
        );
        fee3 = new BluetoothGattCharacteristic(
                MoyoungConstants.UUID_CHARACTERISTIC_DATA_IN,
                BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                0
        );
        fee6 = new BluetoothGattCharacteristic(
                MoyoungConstants.UUID_CHARACTERISTIC_DATA_SPECIAL_2,
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                0
        );

        when(support.getContext()).thenReturn(getContext());
        when(support.getDevice()).thenReturn(device);
        when(support.getMtu()).thenReturn(508);
        when(support.getMTU(0)).thenReturn(511);
        when(support.isConnected()).thenReturn(true);
        when(support.getCharacteristic(MoyoungConstants.UUID_CHARACTERISTIC_DATA_OUT)).thenReturn(fee2);
        when(support.getCharacteristic(MoyoungConstants.UUID_CHARACTERISTIC_DATA_IN)).thenReturn(fee3);
        when(support.getCharacteristic(MoyoungConstants.UUID_CHARACTERISTIC_DATA_SPECIAL_2)).thenReturn(fee6);

        when(support.performInitialized(anyString())).thenAnswer(invocation ->
                createRecordedBuilder(invocation.getArgument(0))
        );
        when(support.createTransactionBuilder(anyString())).thenAnswer(invocation ->
                createRecordedBuilder(invocation.getArgument(0))
        );
        doAnswer(invocation -> {
            final TransactionBuilder builder = invocation.getArgument(0);
            final byte[] packet = invocation.getArgument(1);
            final RecordedTx tx = txByBuilder.get(builder);
            if (tx != null) {
                tx.fee2Writes.add(packet.clone());
            }
            return null;
        }).when(support).sendPacket(any(TransactionBuilder.class), any(byte[].class));
    }

    private TransactionBuilder createRecordedBuilder(final String name) {
        final TransactionBuilder builder = mock(TransactionBuilder.class);
        final RecordedTx tx = new RecordedTx(name);
        txByBuilder.put(builder, tx);

        when(builder.writeChunkedData(any(), any(byte[].class), anyInt())).thenAnswer(invocation -> {
            final BluetoothGattCharacteristic ch = invocation.getArgument(0);
            final byte[] data = invocation.getArgument(1);
            final int requestedChunkLength = invocation.getArgument(2);
            tx.chunkWrites.add(new ChunkWrite(ch, data.clone(), requestedChunkLength));
            return builder;
        });
        when(builder.sleep(anyInt())).thenAnswer(invocation -> {
            tx.sleeps.add(invocation.getArgument(0));
            return builder;
        });
        doAnswer(invocation -> {
            tx.callbackModified = true;
            tx.gattCallback = invocation.getArgument(0);
            return null;
        }).when(builder).setCallback(any());
        doAnswer(invocation -> {
            tx.queued = true;
            queuedTransactions.add(tx);
            return null;
        }).when(builder).queue();

        return builder;
    }

    private static List<byte[]> fee2WritesFrom(final List<RecordedTx> transactions) {
        final List<byte[]> writes = new ArrayList<>();
        for (final RecordedTx tx : transactions) {
            writes.addAll(tx.fee2Writes);
        }
        return writes;
    }

    private static List<ChunkWrite> chunkWritesTo(final List<RecordedTx> transactions, final UUID charUuid) {
        final List<ChunkWrite> writes = new ArrayList<>();
        for (final RecordedTx tx : transactions) {
            for (final ChunkWrite write : tx.chunkWrites) {
                if (write.characteristic != null && charUuid.equals(write.characteristic.getUuid())) {
                    writes.add(write);
                }
            }
        }
        return writes;
    }

    @Test
    public void transfersChunksVerifiesCrcAndSelectsCustomSlot() throws IOException {
        final byte[] payload = new byte[500];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) (i & 0xFF);
        }
        final int crc = MoyoungTypeCWatchFaceFile.calculateCrc16(payload);

        final UploadWatchFaceOperation op = new UploadWatchFaceOperation(
                support,
                payload,
                crc,
                MoyoungConstants.CUSTOM_WATCH_FACE_SLOT_BSW016
        );
        op.perform();

        assertTrue(op.isOperationRunning());
        assertTrue(device.isBusy());

        final List<byte[]> startWrites = fee2WritesFrom(queuedTransactions);
        assertEquals(1, startWrites.size());
        assertArrayEquals(
                new byte[]{(byte) 0xFE, (byte) 0xEA, 0x20, 0x09, 0x74, 0x00, 0x00, 0x01, (byte) 0xF4},
                startWrites.get(0)
        );
        queuedTransactions.clear();

        // Pull chunks 0, 1, 2 (244 + 244 + 12 bytes) + 0x64 ack
        assertTrue(op.onCharacteristicChanged(null, fee3, new byte[]{(byte) 0xFE, (byte) 0xEA, 0x20, 0x07, 0x74, 0x00, 0x00}));
        assertTrue(op.onCharacteristicChanged(null, fee3, new byte[]{(byte) 0xFE, (byte) 0xEA, 0x20, 0x05, 0x64}));
        assertTrue(op.onCharacteristicChanged(null, fee3, new byte[]{(byte) 0xFE, (byte) 0xEA, 0x20, 0x07, 0x74, 0x00, 0x01}));
        assertTrue(op.onCharacteristicChanged(null, fee3, new byte[]{(byte) 0xFE, (byte) 0xEA, 0x20, 0x07, 0x74, 0x00, 0x02}));

        final List<ChunkWrite> fee6Writes = chunkWritesTo(queuedTransactions, MoyoungConstants.UUID_CHARACTERISTIC_DATA_SPECIAL_2);
        assertEquals(3, fee6Writes.size());
        assertEquals(244, fee6Writes.get(0).data.length);
        assertEquals(244, fee6Writes.get(1).data.length);
        assertEquals(12, fee6Writes.get(2).data.length);
        for (final ChunkWrite write : fee6Writes) {
            assertEquals(244, write.requestedChunkLength);
        }

        final ByteArrayOutputStream reassembled = new ByteArrayOutputStream();
        for (final ChunkWrite chunk : fee6Writes) {
            reassembled.write(chunk.data);
        }
        assertArrayEquals(payload, reassembled.toByteArray());
        queuedTransactions.clear();

        // Watch reports matching CRC16
        assertTrue(op.onCharacteristicChanged(null, fee3, new byte[]{
                (byte) 0xFE, (byte) 0xEA, 0x20, 0x09, 0x74, (byte) 0xFF, (byte) 0xFF,
                (byte) ((crc >> 8) & 0xFF), (byte) (crc & 0xFF)
        }));

        assertTrue(op.isOperationFinished());
        assertFalse(device.isBusy());

        assertEquals(1, queuedTransactions.size());
        final RecordedTx finishTx = queuedTransactions.get(0);
        assertTrue(finishTx.queued);
        assertTrue(finishTx.callbackModified);
        assertNull(finishTx.gattCallback);
        assertEquals(List.of(1000, 500), finishTx.sleeps);

        final List<byte[]> finishWrites = fee2WritesFrom(queuedTransactions);
        assertEquals(3, finishWrites.size());
        assertArrayEquals(
                new byte[]{(byte) 0xFE, (byte) 0xEA, 0x20, 0x09, 0x74, 0x00, 0x00, 0x00, 0x00},
                finishWrites.get(0)
        );
        assertArrayEquals(
                new byte[]{(byte) 0xFE, (byte) 0xEA, 0x20, 0x06, 0x19, 0x06},
                finishWrites.get(1)
        );
        assertArrayEquals(
                new byte[]{(byte) 0xFE, (byte) 0xEA, 0x20, 0x05, 0x29},
                finishWrites.get(2)
        );
    }

    @Test
    public void honorsOptionalBaBlockSizeAndChunksToMax244() throws IOException {
        final byte[] payload = new byte[512];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) (i * 3);
        }
        final int crc = MoyoungTypeCWatchFaceFile.calculateCrc16(payload);

        final UploadWatchFaceOperation op = new UploadWatchFaceOperation(
                support,
                payload,
                crc,
                MoyoungConstants.CUSTOM_WATCH_FACE_SLOT_BSW016
        );
        op.perform();
        queuedTransactions.clear();

        // BA block size: 0x0002 * 256 = 512 bytes
        assertTrue(op.onCharacteristicChanged(null, fee3, new byte[]{
                (byte) 0xFE, (byte) 0xEA, 0x20, 0x08, (byte) 0xBA, 0x01, 0x00, 0x02
        }));
        assertTrue(op.onCharacteristicChanged(null, fee3, new byte[]{
                (byte) 0xFE, (byte) 0xEA, 0x20, 0x07, 0x74, 0x00, 0x00
        }));

        final List<ChunkWrite> fee6Writes = chunkWritesTo(queuedTransactions, MoyoungConstants.UUID_CHARACTERISTIC_DATA_SPECIAL_2);
        assertEquals(1, fee6Writes.size());
        assertEquals(244, fee6Writes.get(0).requestedChunkLength);
        assertArrayEquals(payload, fee6Writes.get(0).data);
    }

    @Test
    public void abortsWithoutSelectingSlotOnCrcMismatch() throws IOException {
        final byte[] payload = new byte[200];
        final int crc = MoyoungTypeCWatchFaceFile.calculateCrc16(payload);
        final int badCrc = crc ^ 0x00FF;

        final UploadWatchFaceOperation op = new UploadWatchFaceOperation(
                support,
                payload,
                crc,
                MoyoungConstants.CUSTOM_WATCH_FACE_SLOT_BSW016
        );
        op.perform();
        queuedTransactions.clear();

        assertTrue(op.onCharacteristicChanged(null, fee3, new byte[]{
                (byte) 0xFE, (byte) 0xEA, 0x20, 0x09, 0x74, (byte) 0xFF, (byte) 0xFF,
                (byte) ((badCrc >> 8) & 0xFF), (byte) (badCrc & 0xFF)
        }));

        assertTrue(op.isOperationFinished());
        assertFalse(device.isBusy());
        assertEquals(0, fee2WritesFrom(queuedTransactions).size());
        assertEquals(1, queuedTransactions.size());
        assertTrue(queuedTransactions.get(0).queued);
        assertTrue(queuedTransactions.get(0).callbackModified);
        assertNull(queuedTransactions.get(0).gattCallback);
    }

    @Test
    public void finishesCleanlyOnDisconnect() throws IOException {
        final byte[] payload = new byte[200];
        final UploadWatchFaceOperation op = new UploadWatchFaceOperation(
                support,
                payload,
                MoyoungTypeCWatchFaceFile.calculateCrc16(payload),
                MoyoungConstants.CUSTOM_WATCH_FACE_SLOT_BSW016
        );
        op.perform();

        op.onConnectionStateChange(mock(BluetoothGatt.class), 0, BluetoothProfile.STATE_DISCONNECTED);

        assertTrue(op.isOperationFinished());
        verify(support, atLeastOnce()).onConnectionStateChange(
                ArgumentMatchers.<BluetoothGatt>any(),
                eq(0),
                eq(BluetoothProfile.STATE_DISCONNECTED)
        );
    }
}
