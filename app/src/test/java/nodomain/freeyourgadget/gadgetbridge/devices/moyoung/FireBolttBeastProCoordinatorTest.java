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
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import org.junit.Rule;
import org.junit.Test;

import nodomain.freeyourgadget.gadgetbridge.devices.MockCoordinatorDependencies;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;

public class FireBolttBeastProCoordinatorTest {
    @Rule
    public final MockCoordinatorDependencies coordinatorDependencies = new MockCoordinatorDependencies();

    @Test
    public void exposesMoyoungV2Configuration() {
        final FireBolttBeastProCoordinator coordinator = new FireBolttBeastProCoordinator();
        final GBDevice device = mock(GBDevice.class);

        assertEquals("Fire-Boltt", coordinator.getManufacturer());
        assertEquals(508, coordinator.getMtu());
        assertEquals(8, coordinator.getAlarmSlotCount(device));
        assertTrue(coordinator.supportsHeartRateStreaming());
        assertTrue(coordinator.supportsRemSleep(device));
        assertTrue(coordinator.supportsWatchFaceLayout());
        assertTrue(coordinator.supportsTypeCWatchFaceInstall());
        assertTrue(coordinator.supportsFlashing(device));
        assertEquals(MoyoungConstants.CUSTOM_WATCH_FACE_SLOT_BSW016, coordinator.getCustomWatchFaceSlot());
        assertEquals(240, coordinator.getWatchFaceWidth());
        assertEquals(280, coordinator.getWatchFaceHeight());
        assertEquals(140, coordinator.getWatchFacePreviewWidth());
        assertEquals(163, coordinator.getWatchFacePreviewHeight());
    }
}
