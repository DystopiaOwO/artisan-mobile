# Device Architecture

Artisan Mobile 不應綁定單一烘豆機、公板或廠商協議。專案核心目標是建立可擴充的行動版烘焙監控架構；OLOMO 是內建的第一個 Device Profile，也是首次啟動時的預設 Profile。

## 設計原則

核心層不得直接依賴裝置名稱、廠牌、MAC、Register 或特定配對名稱。

裝置差異應收斂在 Device Profile / Driver 中，例如：

- 如何搜尋 / 辨識裝置
- 使用哪種 Transport
- 使用哪種 Protocol
- Protocol 參數
- Channel / Register 定義
- Scale / Unit
- Polling interval
- 裝置特有能力

## Profile 啟用規則

App 必須維護一個 `activeProfile`。

規則：

1. 第一次啟動、尚未有任何使用者設定時，`activeProfile = OLOMO`。
2. 搜尋裝置時，使用目前 `activeProfile` 定義的 transport 與 matcher。
3. 使用者之後載入新的 Device Profile 時，新的 Profile 立即成為 `activeProfile`。
4. `activeProfile` 必須持久化；下次啟動優先載入上次啟用的 Profile。
5. 若上次的 Profile 已不存在、損毀或無法載入，才 fallback 到內建 OLOMO Profile。
6. 使用者之後若手動切換到其他已載入 Profile，該 Profile 同樣成為新的持久化預設值。

概念流程：

```text
第一次啟動
  ↓
內建 OLOMO Profile
  ↓
activeProfile = OLOMO
  ↓
搜尋 OLOMO 定義的裝置

之後載入 NEW_PROFILE
  ↓
activeProfile = NEW_PROFILE
  ↓
保存 activeProfileId
  ↓
搜尋 NEW_PROFILE 定義的裝置

App 再次啟動
  ↓
讀取 activeProfileId
  ↓
載入 NEW_PROFILE
```

因此「預設 OLOMO」只代表沒有任何既存使用者 Profile 狀態時的 factory default，不代表 App 永遠優先 OLOMO。

## 目標分層

```text
UI
 ↓
ViewModel
 ↓
Roast / Device Session
 ↓
Profile Registry / Active Profile Store
 ↓
Roaster Device Driver
 ↓
Protocol Client
 ↓
Transport
```

### Transport

只處理連線、搜尋能力與 raw bytes，例如：

- Bluetooth Classic RFCOMM / SPP
- BLE（未來）
- USB Serial（未來）
- TCP / WebSocket（未來）

Transport 不應知道 OLOMO、BT/ET、Modbus register 或溫度 scale。

### Protocol Client

只處理協議，例如：

- Modbus RTU
- 廠商私有 serial protocol
- WebSocket device protocol

Modbus client 不應知道某個 Slave/Register 代表豆溫或環境溫度。

### Device Profile / Driver

Device Profile 保存裝置定義；Driver 負責把 Profile、Protocol 與 Transport 組合成可讀取的裝置。

概念上可包含：

```kotlin
data class DeviceProfile(
    val id: String,
    val displayName: String,
    val transport: TransportProfile,
    val discovery: DiscoveryProfile,
    val protocol: ProtocolProfile,
    val channels: List<ChannelProfile>,
    val pollingIntervalMs: Long,
)
```

裝置搜尋條件也屬於 Profile，例如：

```text
OLOMO profile
name prefix: OLOMO
transport: Bluetooth Classic SPP
protocol: Modbus RTU
```

當 OLOMO 是目前 `activeProfile` 時，搜尋才套用 `OLOMO` 前綴 matcher，涵蓋底線和連字號名稱。未來切換至其他 Profile 後，搜尋條件也必須一起切換。

### Profile Registry / Active Profile Store

負責：

- 提供內建 Profile（目前為 OLOMO）
- 管理後續載入的 Profile
- 保存 / 還原 `activeProfileId`
- 驗證 active profile 是否仍可用
- 無有效 Profile 時 fallback 到 OLOMO

Profile Store 不負責 Bluetooth socket、Modbus parsing 或烘焙資料運算。

### Roast / Device Session

負責 App 層的連線狀態、目前 Profile、選定裝置、sample stream 與錯誤狀態。

後續 Roast Engine 再處理：

- BT / ET semantic mapping
- RoR
- roast events
- roast state
- development metrics

## v0.1 策略

v0.1 仍以內建 OLOMO Profile 完成第一條 end-to-end path：

```text
Android
 ↓
activeProfile = OLOMO
 ↓
Bluetooth RFCOMM Transport
 ↓
Modbus RTU Client
 ↓
OLOMO Device Driver
 ↓
兩路溫度
```

但架構必須先保留：

1. OLOMO 是 factory default profile，而不是全域硬編碼裝置。
2. 搜尋由 `activeProfile` 決定。
3. `activeProfileId` 可以被持久化並在啟動時還原。
4. 未來載入新 Profile 後，可以直接取代 OLOMO 成為新的預設 active profile。
5. Modbus RTU client 為通用模組。
6. OLOMO 的 Slave/Register/scale/polling 都放在 OLOMO Profile/Driver。
7. UI 不直接引用 OLOMO register 常數。
8. 新增下一種裝置時，原則上不需要修改既有 Modbus parser 或 Bluetooth transport。

v0.1 不要求真正完成外部 Profile 檔案匯入 UI；只需確保資料模型與 active-profile 狀態管理不阻礙後續加入。

## 第一個 Device Profile

內建 factory default 為 OLOMO，規格見：

[`devices/OLOMO.md`](devices/OLOMO.md)
