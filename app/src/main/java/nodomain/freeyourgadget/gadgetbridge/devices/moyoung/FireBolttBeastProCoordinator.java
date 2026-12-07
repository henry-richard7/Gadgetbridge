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

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;

import java.util.regex.Pattern;

import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;

/**
 * Fire-Boltt Beast Pro (model BSW016, firmware MOY-GOJ3-2.3.3).
 * Uses the MoYoung / Da Fit V2 protocol (MTU-based framing).
 */
public class FireBolttBeastProCoordinator extends AbstractMoyoungDeviceCoordinator {
    @Override
    protected Pattern getSupportedDeviceName() {
        return Pattern.compile("^BSW016$");
    }

    @Override
    public int getDeviceNameResource() {
        return R.string.devicetype_fireboltt_beast_pro;
    }

    @Override
    @DrawableRes
    public int getDefaultIconResource() {
        return R.drawable.ic_device_miwatch;
    }

    @Override
    public String getManufacturer() {
        return "Fire-Boltt";
    }

    @Override
    public int getMtu() {
        return 508;
    }

    @Override
    public int getAlarmSlotCount(final GBDevice device) {
        return 8;
    }

    @Override
    public boolean supportsHeartRateStreaming() {
        return true;
    }

    @Override
    public boolean supportsRemSleep(@NonNull final GBDevice device) {
        return true;
    }

    @Override
    public boolean supportsWatchFaceLayout() {
        return true;
    }

    @Override
    public boolean supportsTypeCWatchFaceInstall() {
        return true;
    }

    @Override
    public byte getCustomWatchFaceSlot() {
        return MoyoungConstants.CUSTOM_WATCH_FACE_SLOT_BSW016;
    }

    @Override
    public int getWatchFaceWidth() {
        return 240;
    }

    @Override
    public int getWatchFaceHeight() {
        return 280;
    }

    @Override
    public int getWatchFacePreviewWidth() {
        return 140;
    }

    @Override
    public int getWatchFacePreviewHeight() {
        return 163;
    }
}
