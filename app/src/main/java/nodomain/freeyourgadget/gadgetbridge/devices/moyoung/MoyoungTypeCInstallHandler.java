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

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;

import androidx.annotation.NonNull;

import java.util.Locale;

import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.activities.install.FwAppInstallerActivity;
import nodomain.freeyourgadget.gadgetbridge.activities.install.InstallActivity;
import nodomain.freeyourgadget.gadgetbridge.devices.InstallHandler;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.model.GenericItem;

public class MoyoungTypeCInstallHandler implements InstallHandler {
    private final Context context;
    private final AbstractMoyoungDeviceCoordinator coordinator;
    private final MoyoungTypeCWatchFaceFile watchFaceFile;
    private Bitmap cachedPreview;
    private boolean previewDecoded;
    private boolean installStarted;

    public MoyoungTypeCInstallHandler(
            @NonNull final Uri uri,
            @NonNull final Context context,
            @NonNull final AbstractMoyoungDeviceCoordinator coordinator
    ) {
        this.context = context;
        this.coordinator = coordinator;
        this.watchFaceFile = new MoyoungTypeCWatchFaceFile(uri, context);
    }

    @NonNull
    @Override
    public Class<? extends Activity> getInstallActivity() {
        return FwAppInstallerActivity.class;
    }

    @Override
    public boolean isValid() {
        return watchFaceFile.isValid();
    }

    @Override
    public void validateInstallation(@NonNull final InstallActivity installActivity, @NonNull final GBDevice device) {
        if (device.isBusy()) {
            installActivity.setInfoText(device.getBusyTask());
            installActivity.setInstallEnabled(false);
            return;
        }

        if (!device.isInitialized()) {
            installActivity.setInfoText(context.getString(R.string.fwapp_install_device_not_ready));
            installActivity.setInstallEnabled(false);
            return;
        }

        if (!watchFaceFile.isValid()) {
            installActivity.setInfoText(context.getString(R.string.fwapp_install_device_not_supported));
            installActivity.setInstallEnabled(false);
            return;
        }

        if (!previewDecoded) {
            cachedPreview = watchFaceFile.decodePreview(
                    coordinator.getWatchFacePreviewWidth(),
                    coordinator.getWatchFacePreviewHeight()
            );
            previewDecoded = true;
        }

        final GenericItem installItem = new GenericItem();
        installItem.setIcon(R.drawable.ic_watchface);
        installItem.setName(context.getString(R.string.kind_watchface));
        installItem.setDetails(String.format(
                Locale.getDefault(),
                "#%d · %dx%d · %d B",
                watchFaceFile.getFaceNumber(),
                watchFaceFile.getWidth(),
                watchFaceFile.getHeight(),
                watchFaceFile.getSize()
        ));
        if (cachedPreview != null) {
            installItem.setPreview(cachedPreview);
        }
        installActivity.setInstallItem(installItem);

        if (installStarted) {
            installActivity.setInstallEnabled(false);
            return;
        }

        final int expectedWidth = coordinator.getWatchFaceWidth();
        final int expectedHeight = coordinator.getWatchFaceHeight();
        if (expectedWidth > 0 && expectedHeight > 0
                && (watchFaceFile.getWidth() != expectedWidth || watchFaceFile.getHeight() != expectedHeight)) {
            installActivity.setInfoText(context.getString(R.string.watchface_resolution_doesnt_match));
            installActivity.setInstallEnabled(false);
            return;
        }

        installActivity.setInfoText(context.getString(R.string.watchface_install_resolution_matches));
        installActivity.setInstallEnabled(true);
    }

    @Override
    public void onStartInstall(@NonNull final GBDevice device) {
        installStarted = true;
        if (!previewDecoded) {
            cachedPreview = watchFaceFile.decodePreview(
                    coordinator.getWatchFacePreviewWidth(),
                    coordinator.getWatchFacePreviewHeight()
            );
            previewDecoded = true;
        }
        watchFaceFile.unsetBytes();
    }
}
