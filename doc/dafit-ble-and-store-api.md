# Da Fit / MoYoung BLE Protocol, Upload Flow & Store API

## 1. GATT Services & Characteristics

Standard BLE services used alongside MoYoung's custom service:

| Service / Characteristic | UUID / Short ID | Role |
| --- | --- | --- |
| Device Name (`Generic Access`) | `0x2A00` | Advertised name (e.g. `BSW016`) |
| Firmware Revision (`Device Info`) | `0x2A26` | Hardware/firmware revision |
| Hardware Revision (`Device Info`) | `0x2A27` | Board/display revision (e.g. `GR240CLS1.1`) |
| Software Revision (`Device Info`) | `0x2A28` | Used as `fv` in Da Fit API (e.g. `MOY-GOJ3-2.3.3`) |
| Manufacturer Name (`Device Info`) | `0x2A29` | `MOYOUNG` (legacy fixed-size) or `MOYOUNG-V2` (MTU-based) |
| MoYoung Primary Service | `0000feea-0000-1000-8000-00805f9b34fb` | Control + data channel |
| Steps Characteristic | `0000fee1-0000-1000-8000-00805f9b34fb` | Real-time pedometer read/notify |
| Control Write (`DATA_OUT`) | `0000fee2-0000-1000-8000-00805f9b34fb` | Outgoing command frames (`write-without-response`) |
| Control Notify (`DATA_IN`) | `0000fee3-0000-1000-8000-00805f9b34fb` | Incoming command replies & pull requests |
| File Stream (`DATA_SPECIAL_2`) | `0000fee6-0000-1000-8000-00805f9b34fb` | Watch face binary chunk writes (`write-without-response`) |

---

## 2. MoYoung V2 Packet Framing

All command packets written to `FEE2` and notified on `FEE3` use the `FE EA` frame header:

```text
Offset  Size  Field     Description
0       2     magic     0xFE 0xEA
2       1     flag      0x10 (if MTU == 20) else 0x20 + ((totalLen >> 8) & 0xFF)
3       1     len_lo    totalLen & 0xFF, where totalLen = 5 + payload.length
4       1     cmd       Command / packet type byte
5       N     payload   Command-specific payload bytes
```

Notifications exceeding a single BLE packet are reassembled across fragments until `totalLen` bytes are collected (`MoyoungPacketIn`).

---

## 3. BLE Queries for the Watch Face Store

Before calling `api.moyoung.com`, the app collects three values from the connected watch:

### 3.1 Firmware Version (`fv`)
Read from standard Device Information Software Revision (`0x2A28`), e.g. `MOY-GOJ3-2.3.3` (normalized as returned by the device).

### 3.2 Supported Template IDs (`tpls`) — `0x84` (`CMD_QUERY_SUPPORT_WATCH_FACE`)
- **Request** (`FEE2`): `FE EA 20 05 84` (empty payload)
- **Reply** (`FEE3`): `FE EA 20 <len> 84 <displayed_hi> <displayed_lo> <tpl_0> <tpl_1> ...`
  - Bytes `0..1` (big-endian `u16`): currently displayed watch face ID.
  - Bytes `2..N`: one byte per supported template ID (`tpls`), joined as CSV for the API (e.g. `0x21` -> `33`).

### 3.3 Free Storage (`max_size`) — `0x5A` / `0xB7`
The official Da Fit app (and `MoyoungDeviceSupport`) sends all three storage probes and takes the largest decoded result (falling back to `DEFAULT_WATCH_FACE_MAX_SIZE = 1048576` bytes / 1 MiB if unanswered):

| Query (`FEE2`) | Command | Request Payload | Reply Payload Format | Decoded KiB |
| --- | --- | --- | --- | --- |
| Storage A | `0x5A` | `08` | `08 <free_bytes_u32_le>` | `free_bytes / 1024` |
| Storage B1 | `0xB7` | `06` | `06 <free_kb_u32_le>` | `max(free_kb, 1)` |
| Storage B2 | `0xB7` | `0A 03` | `0A 03 <free_kb_u32_le>` | `free_kb - 20` if `free_kb > 20`, else `free_kb` |

The API parameter `max_size` is passed in bytes (`freeKb * 1024`).

### 3.4 Watch Face Layout & Resolution — `0x39` (`CMD_QUERY_WATCH_FACE_LAYOUT`)
- **Request** (`FEE2`): `FE EA 20 05 39`
- Tail bytes observed on `BSW016` (`240×280`, preview `140×163`, rectangular `0`):
  `... 00 F0 00 8C 01 18 00 A3 00` (`240`, `140`, `280`, `163`, `shape = 0`).
- Note: Chip-specific newer `0xB4 0x10` / `0xB4 0x11` (`api 0x23`) queries are **not** used by Type C watches like `BSW016`.

---

## 4. Da Fit Watch Face Store HTTP API (`api.moyoung.com`)

Implemented in `MoyoungWatchFaceApiClient.kt` (all requests routed through Gadgetbridge's `InternetUtils`, which respects the user's Android Internet Access / permissions settings and sends `Accept-Language: <lang>`).

### 4.1 Fetch Category Tags & Initial Faces
```http
GET https://api.moyoung.com/faces/v4/tag-list?lang=<lang>&tpls=<csv>&fv=<fv>&p=<page>&per_page=<n>&max_size=<bytes>&tested=yes
```
Response JSON:
- `code`: `0` on success
- `data[]`: array of tag objects:
  - `id` (`int`), `tag_name` (`string`), `is_premium` (`bool`)
  - `faces[]`: array of watch face items (`id`, `name`, `preview`, `file`, `size`, `download`, `uploader`, `tpls[]` or `tpl`)

### 4.2 Paginate Faces Within a Tag
```http
GET https://api.moyoung.com/faces/v4/list?lang=<lang>&tpls=<csv>&fv=<fv>&p=<page>&per_page=<n>&max_size=<bytes>&tested=yes&tag_id=<tagId>
```
Response JSON:
- `code`: `0` on success
- `data[]`: array of watch face items
- `total`: total item count for pagination

### 4.3 Resolve Watch Face Download URL
```http
GET https://api.moyoung.com/faces/v4/face-detail?id=<faceId>&tpls=&lang=<lang>&fv=<fv>&max_size=<bytes>&tested=yes
```
Response JSON:
- `data.file` (or `data[0].file`): direct HTTP/HTTPS URL to the `.bin` binary.
- Binary download is a plain HTTP `GET` (no auth headers; up to 3 attempts in Gadgetbridge).

---

## 5. Type C BLE Watch Face Upload (`0x74` Pull Protocol)

Implemented in `UploadWatchFaceOperation.java`:

1. **Start Transfer (`FEE2`)**:
   ```text
   FE EA 20 09 74 <file_size_u32_be>
   ```
2. **Optional Block-Size Negotiation (`FEE3`)**:
   - Watch may notify `CMD_FILE_TRANSFER_BLOCK_SIZE` (`0xBA`) with 3+ payload bytes:
     `blockSize = (((payload[1] & 0xFF) << 8) | (payload[2] & 0xFF)) * 256`
   - Default block size is `244` bytes (`MAX_WRITE_CHUNK_BYTES`).
3. **Pull Loop (`FEE3` -> `FEE6`)**:
   - Watch requests chunk `N` via `FEE3`:
     ```text
     FE EA 20 07 74 <N_u16_be>
     ```
   - Host writes `data[N * blockSize : min(len, (N + 1) * blockSize)]` to `FEE6` split into `<= 244`-byte `write-without-response` writes.
   - Ignore `CMD_FILE_TRANSFER_ACK` (`0x64`) notifications (idle timer is reset on each packet; 20s idle timeout).
4. **CRC-16 Verification (`FEE3` -> `FEE2`)**:
   - After the final chunk, watch notifies:
     ```text
     FE EA 20 09 74 FF FF <watch_crc_u16_be>
     ```
   - Local CRC-16 is computed across the entire `.bin` file:
     - Polynomial: `0x1021`
     - Initial value: `0xFEEA`
     - No input/output reflection, no final XOR
   - If `watch_crc == expectedCrc`, host finishes by sending on `FEE2`:
     ```text
     FE EA 20 09 74 00 00 00 00
     ```
5. **Select & Refresh Slot (`FEE2`)**:
   - Activate the custom slot (`customSlot = 6` on `BSW016`) using `CMD_SET_DISPLAY_WATCH_FACE` (`0x19`):
     ```text
     FE EA 20 06 19 06
     ```
   - Sleep 500 ms and query `CMD_QUERY_DISPLAY_WATCH_FACE` (`0x29`) to sync state back to Gadgetbridge.
   - Do **not** send `0xB4 0x11` (only for `api 0x23` watches).
