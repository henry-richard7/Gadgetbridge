# Da Fit / MoYoung Watch Face Documentation

This folder documents the reverse-engineered **MoYoung / Da Fit V2** BLE protocol, the **Da Fit online watch face store API** (`api.moyoung.com`), the **Type C** binary watch face format, and Gadgetbridge's in-app store and custom watch face designer.

Verified on physical **Fire-Boltt Beast Pro (`BSW016`)** hardware (`MOY-GOJ3-2.3.3` / `GR240CLS1.1`, `Tpls 33`, `240×280` display, `140×163` preview, custom slot `6`).

---

## Documents

1. **[BLE Protocol, Upload Flow & Store API](dafit-ble-and-store-api.md)**
   - GATT service (`0xFEEA`) & characteristics (`FEE1`, `FEE2`, `FEE3`, `FEE6`)
   - MoYoung V2 packet framing (`FE EA`)
   - Watch face discovery (`0x84` `tpls`, `0x2A28` `fv`, `0x5A`/`0xB7` free storage)
   - `api.moyoung.com/faces/v4/*` endpoints & response schemas
   - Pull-based `0x74` watch face upload, `CRC-16/CCITT` (`init = 0xFEEA`), and slot activation (`0x19`)
2. **[Type C Watch Face Binary Format](dafit-type-c-format.md)**
   - Fixed `1900`-byte little-endian header (`0x81`, `FaceData[39]`, `offsets[250]`, `sizes[250]`)
   - Complete Type C element code table (`0x01`–`0xF8`)
   - Big-endian RGB565 encoding, `RLE_LINE` (`0x08 0x21`) compression, and background pre-compositing
   - Trailing preview blob layout & `Tpls` resolution notes
3. **[Gadgetbridge Designer & Store Architecture](dafit-watchface-designer.md)**
   - Key classes and resource files in Gadgetbridge
   - Store browsing/download pipeline and Custom Watch Face Designer engine
   - Preset persistence (`JSON` + `PNG`) and firmware budget constraints (`39` elements / `250` blobs)
   - Planned expansion roadmap (analog hands, full themes, HSV picker, animations)

---

## Quick Codebase Map

| Component | File |
| --- | --- |
| Protocol constants & Type C codes | [`MoyoungConstants.java`](../app/src/main/java/nodomain/freeyourgadget/gadgetbridge/devices/moyoung/MoyoungConstants.java) |
| Coordinator & UI card actions | [`AbstractMoyoungDeviceCoordinator.java`](../app/src/main/java/nodomain/freeyourgadget/gadgetbridge/devices/moyoung/AbstractMoyoungDeviceCoordinator.java) |
| BSW016 coordinator | [`FireBolttBeastProCoordinator.java`](../app/src/main/java/nodomain/freeyourgadget/gadgetbridge/devices/moyoung/FireBolttBeastProCoordinator.java) |
| BLE support & storage/`tpls` queries | [`MoyoungDeviceSupport.java`](../app/src/main/java/nodomain/freeyourgadget/gadgetbridge/service/devices/moyoung/MoyoungDeviceSupport.java) |
| BLE `0x74` upload operation | [`UploadWatchFaceOperation.java`](../app/src/main/java/nodomain/freeyourgadget/gadgetbridge/service/devices/moyoung/UploadWatchFaceOperation.java) |
| Type C `.bin` parser & validator | [`MoyoungTypeCWatchFaceFile.java`](../app/src/main/java/nodomain/freeyourgadget/gadgetbridge/devices/moyoung/MoyoungTypeCWatchFaceFile.java) |
| Type C `.bin` encoder & `RLE_LINE` | [`MoyoungTypeCWatchFaceBuilder.kt`](../app/src/main/java/nodomain/freeyourgadget/gadgetbridge/devices/moyoung/MoyoungTypeCWatchFaceBuilder.kt) |
| Store BLE reply decoders | [`MoyoungWatchFaceStoreInfo.java`](../app/src/main/java/nodomain/freeyourgadget/gadgetbridge/devices/moyoung/MoyoungWatchFaceStoreInfo.java) |
| `api.moyoung.com` HTTP client | [`MoyoungWatchFaceApiClient.kt`](../app/src/main/java/nodomain/freeyourgadget/gadgetbridge/devices/moyoung/MoyoungWatchFaceApiClient.kt) |
| Store UI & adapter | [`MoyoungWatchFaceStoreActivity.kt`](../app/src/main/java/nodomain/freeyourgadget/gadgetbridge/devices/moyoung/MoyoungWatchFaceStoreActivity.kt) |
| Custom designer engine & renderer | [`MoyoungWatchFaceDesignerEngine.kt`](../app/src/main/java/nodomain/freeyourgadget/gadgetbridge/devices/moyoung/MoyoungWatchFaceDesignerEngine.kt) |
| Custom designer UI & preview view | [`MoyoungWatchFaceDesignerActivity.kt`](../app/src/main/java/nodomain/freeyourgadget/gadgetbridge/devices/moyoung/MoyoungWatchFaceDesignerActivity.kt) |
| Saved design preset store | [`MoyoungWatchFacePresetStore.kt`](../app/src/main/java/nodomain/freeyourgadget/gadgetbridge/devices/moyoung/MoyoungWatchFacePresetStore.kt) |

---

## AI Disclosure

In accordance with [Gadgetbridge's AI-assisted Contributions policy](../CONTRIBUTING.md#ai-assisted-contributions), AI tools were used to assist with drafting, refactoring, unit tests, and generating this documentation for the MoYoung / Da Fit watch face store, Type C binary builder, and custom watch face designer. All changes were reviewed, built, and tested on physical hardware (`BSW016`) by the human contributor/author (`Henry-Richard7`), who takes full responsibility for the code and documentation.
