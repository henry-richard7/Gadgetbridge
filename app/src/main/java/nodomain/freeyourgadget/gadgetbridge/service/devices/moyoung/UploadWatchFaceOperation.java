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

import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothProfile;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Pair;

import androidx.annotation.NonNull;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.devices.moyoung.MoyoungConstants;
import nodomain.freeyourgadget.gadgetbridge.service.btle.AbstractBTLEOperation;
import nodomain.freeyourgadget.gadgetbridge.service.btle.TransactionBuilder;
import nodomain.freeyourgadget.gadgetbridge.service.devices.miband.operations.OperationStatus;
import nodomain.freeyourgadget.gadgetbridge.util.GB;

/**
 * Uploads a MoYoung Type C watch face binary using the pull-based 0x74 protocol on FEE2/FEE3/FEE6.
 */
public class UploadWatchFaceOperation extends AbstractBTLEOperation<MoyoungDeviceSupport> {
    private static final Logger LOG = LoggerFactory.getLogger(UploadWatchFaceOperation.class);
    static final int MAX_WRITE_CHUNK_BYTES = 244;
    private static final long IDLE_TIMEOUT_MS = 20_000L;

    private final byte[] data;
    private final int expectedCrc;
    private final byte customSlot;
    private final Handler timeoutHandler = new Handler(Looper.getMainLooper());
    private final Runnable timeoutRunnable = () -> {
        if (isOperationRunning()) {
            LOG.error("Timed out waiting for watch face chunk request");
            fail(getContext().getString(R.string.uploadwatchfaceoperation_failed));
        }
    };

    private MoyoungPacketIn packetIn = new MoyoungPacketIn();
    private int blockSize = MAX_WRITE_CHUNK_BYTES;
    private int lastReportedPercent = -1;
    private int lastNotifiedPercent = -1;
    private boolean finishedSent = false;

    public UploadWatchFaceOperation(
            @NonNull final MoyoungDeviceSupport support,
            @NonNull final byte[] data,
            final int expectedCrc,
            final byte customSlot
    ) {
        super(support);
        this.data = data;
        this.expectedCrc = expectedCrc & 0xFFFF;
        this.customSlot = customSlot;
    }

    @Override
    protected void prePerform() throws IOException {
        if (getCharacteristic(MoyoungConstants.UUID_CHARACTERISTIC_DATA_OUT) == null
                || getCharacteristic(MoyoungConstants.UUID_CHARACTERISTIC_DATA_SPECIAL_2) == null) {
            final String failed = getContext().getString(R.string.uploadwatchfaceoperation_failed);
            broadcastFailure(failed);
            throw new IOException("Required MoYoung transfer characteristics are unavailable");
        }
        getDevice().setBusyTask(R.string.uploading_watchface, getContext());
        getDevice().sendDeviceUpdateIntent(getContext());
        updateProgress(0, true);
    }

    @Override
    protected void doPerform() throws IOException {
        try {
            resetIdleTimeout();
            final TransactionBuilder builder = performInitialized("upload watchface start");
            final byte[] sizePayload = ByteBuffer.allocate(4)
                    .order(ByteOrder.BIG_ENDIAN)
                    .putInt(data.length)
                    .array();
            getSupport().sendPacket(
                    builder,
                    MoyoungPacketOut.buildPacket(
                            getSupport().getMtu(),
                            MoyoungConstants.CMD_FILE_TRANSFER_WATCHFACE,
                            sizePayload
                    )
            );
            builder.queue();
        } catch (final IOException e) {
            fail(getContext().getString(R.string.uploadwatchfaceoperation_failed));
            throw e;
        }
    }

    @Override
    public boolean onCharacteristicChanged(
            final BluetoothGatt gatt,
            final BluetoothGattCharacteristic characteristic,
            final byte[] value
    ) {
        if (!isOperationRunning()) {
            return super.onCharacteristicChanged(gatt, characteristic, value);
        }

        if (characteristic.getUuid().equals(MoyoungConstants.UUID_CHARACTERISTIC_DATA_IN)) {
            if (packetIn.putFragment(value)) {
                final Pair<Byte, byte[]> packet = MoyoungPacketIn.parsePacket(packetIn.getPacket());
                packetIn = new MoyoungPacketIn();
                if (packet != null && handlePacket(packet.first, packet.second)) {
                    return true;
                }
            }
        }

        return super.onCharacteristicChanged(gatt, characteristic, value);
    }

    @Override
    public void onConnectionStateChange(final BluetoothGatt gatt, final int status, final int newState) {
        if (newState == BluetoothProfile.STATE_DISCONNECTED && isOperationRunning()) {
            LOG.warn("Disconnected during watch face upload");
            fail(getContext().getString(R.string.uploadwatchfaceoperation_failed));
        }
        super.onConnectionStateChange(gatt, status, newState);
    }

    private boolean handlePacket(final byte packetType, @NonNull final byte[] payload) {
        if (packetType == MoyoungConstants.CMD_FILE_TRANSFER_BLOCK_SIZE && payload.length >= 3) {
            final int negotiated = (((payload[1] & 0xFF) << 8) | (payload[2] & 0xFF)) * 256;
            if (negotiated > 0) {
                blockSize = negotiated;
            }
            LOG.debug("Watch announced block size: {} bytes", blockSize);
            resetIdleTimeout();
            return true;
        }

        if (packetType == MoyoungConstants.CMD_FILE_TRANSFER_ACK) {
            resetIdleTimeout();
            return true;
        }

        if (packetType == MoyoungConstants.CMD_FILE_TRANSFER_WATCHFACE) {
            resetIdleTimeout();
            if (payload.length == 2) {
                final int chunkIndex = ((payload[0] & 0xFF) << 8) | (payload[1] & 0xFF);
                sendChunk(chunkIndex);
                return true;
            }
            if (payload.length >= 4) {
                cancelIdleTimeout();
                if (payload[0] == (byte) 0xFF && payload[1] == (byte) 0xFF) {
                    final int watchCrc = ((payload[2] & 0xFF) << 8) | (payload[3] & 0xFF);
                    if (watchCrc != expectedCrc) {
                        LOG.error(
                                "Watch face CRC16 mismatch: watch=0x{} local=0x{}",
                                String.format("%04X", watchCrc),
                                String.format("%04X", expectedCrc)
                        );
                        fail(getContext().getString(R.string.uploadwatchfaceoperation_failed));
                        return true;
                    }
                    LOG.info("Watch face CRC16 matched: 0x{}", String.format("%04X", watchCrc));
                }
                finishTransfer();
                return true;
            }
        }

        return false;
    }

    private void sendChunk(final int chunkIndex) {
        final int offset = chunkIndex * blockSize;
        if (offset < 0 || offset >= data.length) {
            LOG.warn("Ignoring out-of-range watch face chunk {} (offset {}, len {})", chunkIndex, offset, data.length);
            return;
        }

        final BluetoothGattCharacteristic fileCharacteristic =
                getCharacteristic(MoyoungConstants.UUID_CHARACTERISTIC_DATA_SPECIAL_2);
        if (fileCharacteristic == null) {
            fail(getContext().getString(R.string.uploadwatchfaceoperation_failed));
            return;
        }

        final int end = Math.min(data.length, offset + blockSize);
        final byte[] block = Arrays.copyOfRange(data, offset, end);

        final TransactionBuilder builder = createTransactionBuilder("upload watchface chunk " + chunkIndex);
        builder.writeChunkedData(fileCharacteristic, block, MAX_WRITE_CHUNK_BYTES);
        builder.queue();

        final int percent = (int) Math.min(99L, ((long) end * 100L) / data.length);
        updateProgress(percent, false);
    }

    private void finishTransfer() {
        if (finishedSent) {
            return;
        }
        finishedSent = true;
        cancelIdleTimeout();
        operationStatus = OperationStatus.FINISHED;

        final TransactionBuilder builder = createTransactionBuilder("finish watchface upload");
        getSupport().sendPacket(
                builder,
                MoyoungPacketOut.buildPacket(
                        getSupport().getMtu(),
                        MoyoungConstants.CMD_FILE_TRANSFER_WATCHFACE,
                        new byte[]{0x00, 0x00, 0x00, 0x00}
                )
        );
        builder.sleep(1000);
        getSupport().sendPacket(
                builder,
                MoyoungPacketOut.buildPacket(
                        getSupport().getMtu(),
                        MoyoungConstants.CMD_SET_DISPLAY_WATCH_FACE,
                        new byte[]{customSlot}
                )
        );
        builder.sleep(500);
        builder.setCallback(null);
        getSupport().sendPacket(
                builder,
                MoyoungPacketOut.buildPacket(
                        getSupport().getMtu(),
                        MoyoungConstants.CMD_QUERY_DISPLAY_WATCH_FACE,
                        new byte[0]
                )
        );
        builder.queue();

        unsetBusy();

        final String completeMessage = getContext().getString(R.string.uploadwatchfaceoperation_complete);
        GB.updateInstallNotification(completeMessage, false, 100, getContext());
        final LocalBroadcastManager broadcastManager = LocalBroadcastManager.getInstance(getContext());
        broadcastManager.sendBroadcast(new Intent(GB.ACTION_SET_PROGRESS_BAR).putExtra(GB.PROGRESS_BAR_PROGRESS, 100));
        broadcastManager.sendBroadcast(new Intent(GB.ACTION_SET_INFO_TEXT).putExtra(GB.DISPLAY_MESSAGE_MESSAGE, completeMessage));
        broadcastManager.sendBroadcast(new Intent(GB.ACTION_SET_PROGRESS_TEXT).putExtra(GB.DISPLAY_MESSAGE_MESSAGE, getContext().getString(R.string.installation_successful)));
        broadcastManager.sendBroadcast(new Intent(GB.ACTION_SET_FINISHED));
    }

    private void fail(@NonNull final String message) {
        cancelIdleTimeout();
        operationStatus = OperationStatus.FINISHED;

        if (getDevice() != null && getDevice().isConnected()) {
            final TransactionBuilder builder = createTransactionBuilder("reset watchface upload callback");
            builder.setCallback(null);
            builder.queue();
            unsetBusy();
        }
        broadcastFailure(message);
    }

    private void broadcastFailure(@NonNull final String message) {
        GB.updateInstallNotification(message, false, 0, getContext());
        final LocalBroadcastManager broadcastManager = LocalBroadcastManager.getInstance(getContext());
        broadcastManager.sendBroadcast(new Intent(GB.ACTION_SET_INFO_TEXT).putExtra(GB.DISPLAY_MESSAGE_MESSAGE, message));
        broadcastManager.sendBroadcast(new Intent(GB.ACTION_SET_PROGRESS_TEXT).putExtra(GB.DISPLAY_MESSAGE_MESSAGE, message));
        broadcastManager.sendBroadcast(new Intent(GB.ACTION_SET_FINISHED));
    }

    private void updateProgress(final int percent, final boolean indeterminate) {
        if (!indeterminate && percent == lastReportedPercent) {
            return;
        }
        lastReportedPercent = percent;

        final String uploadingText = getContext().getString(R.string.uploading_watchface);
        if (indeterminate || percent - lastNotifiedPercent >= 2 || percent == 0) {
            lastNotifiedPercent = percent;
            GB.updateInstallNotification(uploadingText, true, percent, getContext());
        }

        final LocalBroadcastManager broadcastManager = LocalBroadcastManager.getInstance(getContext());
        final Intent progressIntent = new Intent(GB.ACTION_SET_PROGRESS_BAR);
        if (indeterminate) {
            progressIntent.putExtra(GB.PROGRESS_BAR_INDETERMINATE, true);
        } else {
            progressIntent.putExtra(GB.PROGRESS_BAR_PROGRESS, percent);
        }
        broadcastManager.sendBroadcast(progressIntent);
        broadcastManager.sendBroadcast(new Intent(GB.ACTION_SET_PROGRESS_TEXT).putExtra(GB.DISPLAY_MESSAGE_MESSAGE, uploadingText));
    }

    private void resetIdleTimeout() {
        timeoutHandler.removeCallbacks(timeoutRunnable);
        timeoutHandler.postDelayed(timeoutRunnable, IDLE_TIMEOUT_MS);
    }

    private void cancelIdleTimeout() {
        timeoutHandler.removeCallbacks(timeoutRunnable);
    }
}
