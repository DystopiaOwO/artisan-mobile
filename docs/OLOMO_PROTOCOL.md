# OLOMO 通訊規格

本文件整理目前已取得的 OLOMO Artisan 公板通訊資訊，供 Android App 實作與實機驗證使用。

## 資料來源

目前規格來自：

- 使用者自有設備的實測
- 廠商提供的連線說明與 Artisan 設定檔（原文件不收錄於本 repo，以下只整理事實性的通訊參数）
- Artisan 的 Modbus 裝置設定方式

原始廠商文件不收錄於此 repository；因此本文件會區分「已確認」與「待實機驗證」。

## 1. 無線連線

### 已確認

Windows 原廠流程會：

1. 搜尋名稱格式為 `OLOMO_15XXXXX` 的 Bluetooth 裝置
2. 使用廠商提供的配對碼配對（本 repo 不收錄）
3. 配對後取得一個 Windows `COMx`
4. Artisan 的 Modbus 設定再使用該 COM Port

### 推定、待 Android 實機確認

上述行為高度符合 Bluetooth Classic Serial Port Profile（SPP）/ RFCOMM。

Android v0.1 先嘗試標準 SPP UUID：

```text
00001101-0000-1000-8000-00805F9B34FB
```

若標準 SPP UUID 無法連線，不可自行猜測其他私有協議；應先記錄 bonded device UUID、例外與實機資訊再決定下一步。

## 2. Serial / Modbus 基本參數

廠商 Artisan 設定中的有效 Modbus 參數（整理後）：

```text
baud rate 9600, 8 data bits, no parity, 1 stop bit, timeout 0.4 s
```

因此目前使用：

```text
9600 baud
8 data bits
No parity
1 stop bit
Timeout 0.4 s
```

Android Bluetooth RFCOMM 本身不需要像實體 UART 一樣設定 baud rate，但這些參數仍是原始 Artisan / 虛擬 COM 端的設備協議依據，必須保留在文件中。

## 3. Modbus RTU Register

兩個有效 input：

```text
Input 1: slave 1, register 4096, function 03, integer (non-float, non-BCD), Celsius
Input 2: slave 2, register 4096, function 03, integer (non-float, non-BCD), Celsius
```

轉成 Modbus 定義：

| Channel | Slave ID | Function | Register | Quantity | Format |
| --- | ---: | ---: | ---: | ---: | --- |
| 1 | 1 | `03` Read Holding Registers | `4096 / 0x1000` | 1 | UInt16 |
| 2 | 2 | `03` Read Holding Registers | `4096 / 0x1000` | 1 | UInt16 |

## 4. Request Frame

### Channel 1

不含 CRC 的內容：

```text
01 03 10 00 00 01
```

欄位：

```text
01       Slave ID
03       Read Holding Registers
10 00    Start Address = 0x1000
00 01    Quantity = 1
```

### Channel 2

不含 CRC：

```text
02 03 10 00 00 01
```

CRC 必須由程式依 Modbus CRC16 計算；production code 不可 hard-code 完整 request bytes。

## 5. Response Frame

正常 FC03 response 預期：

```text
SLAVE 03 02 DATA_HI DATA_LO CRC_LO CRC_HI
```

例如：

```text
01 03 02 00 FD xx xx
```

代表 raw register value：

```text
0x00FD = 253
```

Parser 必須驗證：

- Slave ID
- Function Code
- Byte Count
- Frame length
- CRC16
- Modbus exception response (`function | 0x80`)

## 6. 溫度 Scale

原設定的兩個 input 都未設除數，但廠商 Artisan 畫面顯示為 `1/10`。

v0.1 暫定：

```text
scaledTemperature = rawValue * 0.1
```

程式中使用集中常數，例如：

```kotlin
const val OLOMO_DEFAULT_SCALE = 0.1
```

不要把 `/10` 寫死在 Modbus parser 內。

第一次實機測試一定要同時顯示：

```text
Raw value
Scaled value
```

用室溫讀值確認比例是否正確。

## 7. BT / ET Mapping

2026-11-19 實機結論：

```text
Slave 1 / Channel 1 = BT（豆溫）
Slave 2 / Channel 2 = ET（環境溫／爐溫）
```

廠商 Artisan 設定檔把 ET 設為 input 1、BT 設為 input 2，與探頭實際語意相反，不再作為 App 預設。沒有自訂設定時只在 OLOMO profile 套用上述預設；設備頁仍可對調，已保存的對應優先。Transport 與通用 Modbus parser 不寫死 BT / ET。

## 8. Polling

廠商 Artisan 設定（整理後）：

```text
sampling interval 3000 ms, oversampling on
```

v0.1 固定每 `3000 ms` 進行一次完整 sample：

```text
Read Slave 1
    ↓ wait response
Read Slave 2
    ↓ wait response
Create RoastSample
```

禁止同時送出兩筆 Modbus request。

同一個 RFCOMM stream 的 transaction 必須序列化。

後續若要提高更新率，必須先以實機確認 1 s / 500 ms 的穩定度；v0.1 不自行調快。

## 9. Error Handling

單一 channel 失敗不應讓 App crash。

每筆 sample 可分別保存：

```kotlin
data class ChannelReading(
    val raw: Int?,
    val temperature: Double?,
    val error: String?
)
```

至少處理：

- RFCOMM disconnect
- read timeout
- incomplete frame
- wrong CRC
- wrong slave ID
- wrong function code
- wrong byte count
- Modbus exception response
- IOException

## 10. Debug 資訊

v0.1 UI 必須保留可折疊 Debug panel：

- Bluetooth device name
- MAC address
- Connection state
- Last TX HEX
- Last RX HEX
- Response time
- Parsed slave ID
- Register
- Raw value
- Scaled value
- CRC OK / FAIL
- Last error

這些資訊是第一輪實機驗證的重要依據，不要為了簡化 UI 移除。

## 11. 尚待確認

- Android 是否可直接使用標準 SPP UUID 建立 RFCOMM socket
- 實際裝置是否回報可用 UUID / service record
- `0.1` scale 是否與所有韌體版本一致
- 3000 ms 以下 polling interval 的穩定度
- 是否有額外 register（火力、風門、轉速等）可讀寫
- 是否存在另一份多通道 / 火力曲線設定檔可取得完整 register map

在這些項目實機確認以前，不要把推測當成 protocol guarantee。
