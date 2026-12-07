# Gadgetbridge Da Fit Store & Watch Face Designer Architecture

## 1. Entry Points

When a Type C MoYoung device (`coordinator.supportsTypeCWatchFaceInstall() == true`) is initialized, `AbstractMoyoungDeviceCoordinator` exposes two device card actions and preferences in `devicesettings_moyoung_watchface.xml`:

1. **Da Fit Watch Face Store** (`MoyoungWatchFaceStoreActivity`)
2. **Custom Watch Face Designer** (`MoyoungWatchFaceDesignerActivity`)

Manual `.bin` installation is also supported via `MoyoungTypeCInstallHandler` -> `FwAppInstallerActivity` -> `MoyoungDeviceSupport` -> `UploadWatchFaceOperation`.

---

## 2. Online Watch Face Store Pipeline

1. **BLE Metadata Query**:
   - Opening `MoyoungWatchFaceStoreActivity` triggers `CONFIG_QUERY_WATCH_FACE_STORE_INFO` in `MoyoungDeviceSupport`.
   - Queries `CMD_QUERY_SUPPORT_WATCH_FACE` (`0x84`) and storage (`0x5A 08`, `0xB7 06`, `0xB7 0A 03`), storing `EXTRA_WATCH_FACE_TPLS`, `EXTRA_WATCH_FACE_DISPLAYED_ID`, and `EXTRA_WATCH_FACE_MAX_SIZE` on `GBDevice`.
   - `fv` is read from `device.getFirmwareVersion()` (`0x2A28`).
2. **HTTP Browsing (`MoyoungWatchFaceApiClient`)**:
   - Calls `/faces/v4/tag-list` for category chips and initial cards, then `/faces/v4/list` for infinite scroll per tag, and `/faces/v4/face-detail` to resolve the `.bin` download URL.
   - Preview images load via `MoyoungWatchFacePreviewLoader` (Coil 3) using `InternetUtils`.
3. **Install**:
   - Downloads `.bin` atomically (`.part` -> rename) into app cache and launches `InstallLauncher.startInstall(context, fileUri)` which routes through `MoyoungTypeCInstallHandler`.

---

## 3. Custom Watch Face Designer Pipeline

### 3.1 Data Model & Renderer (`MoyoungWatchFaceDesignerEngine.kt`)
- **State (`MoyoungWatchFaceDesign`)**:
  - Watch dimensions (`240×280`, preview `140×163`), `DesignPreset` (`SPORTY_HUD`, `PHOTO_MINIMAL`, `CLASSIC_STACKED`), `ClockLayout` (`INLINE`, `STACKED`), `ClockFontStyle` (`SEVEN_SEGMENT`, `BOLD_SANS`, `MODERN_MONO`, `OUTLINE`), `TimeSize`, `is24Hour`, `DateFormatStyle` (`MM_DD`, `DD_MM`, `MMM_DD`, `DD_MM_YY`), `DistanceUnit` (`KM`, `MI`).
  - Background styling: dual colors (`backgroundColor`, `secondaryBgColor`), `GradientDirection` (`SOLID`, `VERTICAL`, `DIAGONAL`, `RADIAL`), photo crop (`photoZoom`, `photoPanX`, `photoPanY`), `PhotoFilter` (`NONE`, `BW`, `SEPIA`, `VIVID`, `SOFT_BLUR`), `dimOverlayPercent`, `vignettePercent`.
  - Card container styling: `CardStyle` (`NONE`, `GLASS_FILL`, `OUTLINE`, `PILL`), `cardOpacityPercent` (stepped `20..100` in increments of `5`).
  - Per-widget placement (`Map<WidgetId, WidgetPlacement>`): `enabled`, `x`, `y`, `WidgetScale` (`SMALL 0.85x`, `NORMAL 1.0x`, `LARGE 1.2x`), `colorOverride`.
- **Supported Widgets (`WidgetId`)**:
  - `TIME`, `DATE`, `DAY_NAME`, `BATTERY`, `STEPS`, `STEPS_BAR`, `HEART_RATE`, `CALORIES`, `WEATHER` (`0xD7`), `DISTANCE` (`0xA2` + `0xA5`/`0xA6`), `BT_STATUS` (`0xC0`/`0xC1`), `CUSTOM_LABEL` (baked directly onto the background bitmap — consumes `0` elements/blobs).
- **Preview vs Build**:
  - `renderPreviewMockup()` renders live WYSIWYG output inside `MoyoungWatchFacePreviewView` with drag-and-drop widget repositioning, grid snap helpers, and active selection outlines.
  - `buildTypeCFace()` renders the final background + pre-composited glyph/progress blob sets into `TypeCFaceBuilder` and emits a valid Type C `.bin` (`BuiltTypeCFace`).
  - Hard firmware budgets (`39` elements, `250` blobs) are enforced and surfaced via `TypeCFaceBudgetException`.

### 3.2 Preset Persistence (`MoyoungWatchFacePresetStore.kt`)
- Saves/loads complete designs as `JSON` + optional `photo.png` inside `filesDir/moyoung_designer_presets/<id>/`.
- Menu actions allow saving named designs, reopening saved designs, resetting widget positions only, resetting everything, exporting `.bin`, or installing straight to the connected watch.

---

## 4. Planned Expansion Roadmap (Full Custom Themes & Watch Faces)

1. **Analog & Hybrid Watch Faces**:
   - Support `HAND_HOUR` (`0xF1`), `HAND_MINUTE` (`0xF2`), `HAND_SEC` (`0xF3`), and center pins (`0xF4`/`0xF5`).
   - Configurable dial rings, hour/minute ticks, Roman/Arabic indices, and hybrid digital+analog layouts.
2. **Theme System, Colors & Typography**:
   - One-tap full theme packs (*AMOLED Minimal*, *Retro LCD*, *Cyberpunk Neon*, *Chronograph*, *Pastel*).
   - Full HSV/Hex color picker + automatic color palette extraction from the user's background photo.
   - Custom `.ttf`/`.otf` font loading and canvas decorations (bezel frames, glow rings, sticker overlays).
3. **Additional Type C Firmware Elements**:
   - Progress arcs/bars for Heart Rate (`0x80`), Calories (`0x90`), Distance (`0xA0`), and Step Goal (`0x76`).
   - `TAP_TO_CHANGE` (`0xF6`) multi-background switching and `ANIMATION` (`0xF7`/`0xF8`) sprite loops using header `sizes[0]` (`animationFrames`).
   - Center/right text alignment (`_CA`/`_RA`) once verified on physical hardware.
4. **Pro Studio UX**:
   - Magnetic center-snap guides, live element/blob budget meter (`elements/39`, `blobs/250`), multi-resolution/`Tpls` circular mask previews, and `.bin` background remixing.
