# Artisan Mobile

> **聲明**：本專案是獨立開發的 Android App，與 Artisan 專案（[artisan-roaster-scope/artisan](https://github.com/artisan-roaster-scope/artisan)）及 OLOMO 均無隸屬、合作或背書關係。「Artisan」「OLOMO」等名稱屬於各自權利人，本專案僅用於說明檔案格式與設備相容性。本專案只產生與 Artisan 相容的 `.alog` 檔案格式，不包含 Artisan 的原始碼。
>
> **Disclaimer**: Artisan Mobile is an independent project. It is not affiliated with, endorsed by, or sponsored by the Artisan project (artisan-roaster-scope) or OLOMO. It only writes files compatible with the Artisan `.alog` format and contains no Artisan source code.

Android 行動版咖啡烘焙監控 App。目標不是綁定單一烘豆機或公板，而是建立可擴充的裝置架構，讓不同設備透過各自的 Device Profile / Driver 接入。

目前第一個實作並進行驗收的裝置是 **OLOMO Artisan 公板**。OLOMO 同時是 App 在「尚未載入任何其他設定檔」時的內建預設 Profile。

> 裝置接入與烘焙核心已有實作；即時入豆與手動出豆流程正在 ART-50 分支開發及審查。OLOMO 的完整真機連線、取樣及烘焙流程仍待驗收。完整 roadmap 見 [`docs/ROADMAP.md`](docs/ROADMAP.md)。

## Profile 行為

App 維護一個目前啟用的 `activeProfile`：

```text
第一次啟動
→ 預設載入內建 OLOMO Profile

之後載入新的機器 Profile
→ 新 Profile 立即成為 activeProfile
→ 保存為新的預設

下次啟動
→ 優先還原上次使用的 Profile
→ 若該 Profile 無效或不存在，再 fallback 到 OLOMO
```

目前設備頁依啟用的 Profile 篩選已配對裝置；內建 OLOMO 的名稱前綴為 `OLOMO`，其他 Profile 使用各自的 matcher。首次使用時，先在 Android 藍牙設定中配對，再回 App 選取設備。

## 可重用 modules

烘焙 domain 與 Android 裝置能力已拆成兩個可版本化的 Gradle modules：`artisan-core` 是純 Kotlin/JVM 的 session、sample、RoR、event 與 persistence API；`artisan-android` 提供通用 Device Profile、Bluetooth SPP、Modbus 與 Android transport adapters。Artisan App 是這些 modules 的消費者；OLOMO factory profile 與 Compose UI 留在 App。模組 ownership、public API、依賴 pin 與升級規則見 [`docs/MODULES_AND_VERSIONING.md`](docs/MODULES_AND_VERSIONING.md)。
## 目標架構

```text
Android 手機 / 平板
    │
    ├─ Mobile UI
    ├─ Roast Session / Presentation
    ├─ Profile Registry / Active Profile Store
    ├─ Roaster Device Driver
    ├─ Protocol Client
    └─ Transport
```

第一條實作路徑：

```text
內建 OLOMO Profile
    ↓
OLOMO Device Driver
    ↓
Modbus RTU Client
    ↓
Bluetooth RFCOMM Transport
```

設備層向上提供標準化 sample stream：

```text
Device Driver
    ↓
Standardized Sample Stream
    ↓
Roast Session Core
    ├─ Live Chart
    ├─ RoR Engine
    ├─ Roast Events
    └─ Persistence / History
```

未來可以加入其他 Bluetooth、BLE、USB Serial、TCP / WebSocket 或不同協議設備，而不需要重寫 Roast Session、圖表、RoR 或歷史資料核心。

詳細分層見 [`docs/DEVICE_ARCHITECTURE.md`](docs/DEVICE_ARCHITECTURE.md)。

## v0.1 — OLOMO Bluetooth/Modbus PoC

v0.1 建立第一條可驗收的設備接入鏈：

```text
Android → Device Profile → Bluetooth Classic SPP → Modbus RTU → Temperature Samples
```

範圍包含：

- Android 專案骨架與 Bluetooth 權限
- Device Profile / Registry / `activeProfileId`
- OLOMO factory-default Profile
- 本機 JSON Profile Loader 與 validation
- Device Profile 管理 / 匯入 UI
- 已配對裝置列舉與選擇
- RFCOMM / SPP 連線、斷線與重連
- 通用 Modbus RTU Function Code 03 client
- Modbus CRC16 與 response validation
- OLOMO 雙 Slave / Register polling
- 原始 register value 與攝氏溫度顯示
- Debug TX / RX HEX、latency、CRC 與錯誤資訊
- OLOMO 實機 End-to-End 驗收與 Protocol Freeze（尚待完成）

目前範圍外：

- 第二種實機 Device Driver
- 雲端同步
- 火力、風門、轉速或 PID 控制

## v0.2 — Roast Session & Core Roasting Features

烘焙核心將設備 sample stream 轉成烘焙工作流程：

- `ART-9` — Roast Session Core 與標準化 Sample Stream
- `ART-10` — 即時 ET / BT 烘焙曲線
- `ART-11` — RoR 計算引擎與 smoothing 策略
- `ART-12` — Roast Event 系統
- `ART-13` — Roast Session 本機持久化
- `ART-14` — 烘焙歷史與歷史曲線檢視
- `ART-15` — v0.2 整合驗收與 Release APK

Roast Session Core 不得直接依賴 OLOMO、Bluetooth、Modbus 或 register。

ART-50 開發分支的操作流程：

1. 手動開始烘焙紀錄，開始追蹤 Profile 對應的 BT。
2. BT 自開始後的高點下降至少 5°C，連續兩筆有效樣本確認後，自動記錄投豆；事件時間取第一次跨越門檻的樣本。必要時可手動補記投豆。
3. 手動記錄一爆等事件；出豆時按「出豆並結束」，記錄出豆並完成本機保存。保存失敗時可重試。

上述流程已有程式及測試，尚未以實際烘豆確認自動投豆、溫度與出豆保存的完整流程。

完整版本目標與依賴關係見 [`docs/ROADMAP.md`](docs/ROADMAP.md)。

## Device Profile 原則

設備專屬資訊只能放在對應 Profile / Driver，例如：

- 裝置搜尋 / matcher
- Transport 類型
- Protocol 類型
- Slave / Register
- Channel scale / unit
- Polling interval
- 裝置能力

通用 Bluetooth transport 不知道 OLOMO；通用 Modbus parser 不知道 BT / ET 或溫度 scale。

## 第一個支援裝置：OLOMO

目前已知 OLOMO 條件：

| 項目 | 設定 |
| --- | --- |
| Role | 內建 factory default Profile |
| Device matcher | 名稱 prefix `OLOMO`（涵蓋 `OLOMO_` 和 `OLOMO-`） |
| Wireless | Bluetooth，Windows 配對後建立 COM Port |
| Pairing | 使用廠商提供的配對碼（本 repo 不收錄） |
| Transport | Bluetooth Classic / SPP（待 Android 實機最終確認） |
| Serial | `9600 / 8N1` |
| Timeout | `0.4 s` |
| Protocol | Modbus RTU |
| Channel 1 | Slave `1`, FC03, Register `4096 (0x1000)`, Quantity `1` |
| Channel 2 | Slave `2`, FC03, Register `4096 (0x1000)`, Quantity `1` |
| Default scale | `0.1`（仍需完整真機驗證） |
| Initial polling | `3000 ms` |

沒有自訂通道設定時，內建語意為 Channel 1 / Slave 1 對應豆溫（BT），Channel 2 / Slave 2 對應環境溫／爐溫（ET）。這是 2026-11-19 的實機結論；廠商 Artisan 設定檔記錄的輸入編號相反。使用者可在設備頁對調通道，已保存的對應不會被新預設覆蓋。scale 與 SPP 行為仍需實機驗證。

完整 OLOMO 資料見 [`docs/devices/OLOMO.md`](docs/devices/OLOMO.md)。

## 專案管理

本專案採 **GitHub + Linear**：

- GitHub：程式碼、branch、commit、PR、CI、review
- Linear：需求拆解、驗收條件、依賴與進度
- Linear Team：`Artisan Mobile`
- Linear Project：`Artisan Mobile`
- Issue prefix：`ART-`

目前版本任務：

| Milestone | Issues |
| --- | --- |
| v0.1 — OLOMO Bluetooth/Modbus PoC | `ART-1` ～ `ART-8` |
| v0.2 — Roast Session & Core Roasting Features | `ART-9` ～ `ART-15` |

實際 Issue 狀態以 Linear 為準；GitHub 文件只維護版本目標與架構。

開發流程與 branch / PR 規則見 [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md)。

## 技術方向

- Kotlin
- 原生 Android
- `minSdk 26`
- Jetpack Compose
- Transport / Protocol / Device Driver / Roast Session / UI 分層
- 優先本機、離線可用
- 未有需求前不加入 Firebase、Analytics、帳號、雲端或不必要的 `INTERNET` permission

## 文件

- [`docs/ROADMAP.md`](docs/ROADMAP.md) — v0.1 / v0.2 Roadmap 與 Issue 依賴
- [`docs/DEVICE_ARCHITECTURE.md`](docs/DEVICE_ARCHITECTURE.md) — 通用裝置分層、Profile 啟用與擴充原則
- [`docs/ROAST_SESSION.md`](docs/ROAST_SESSION.md) — ART-9 Roast Session Core 與標準化 sample 契約
- [`docs/ROAST_CHART.md`](docs/ROAST_CHART.md) — ART-10 即時烘焙曲線與 semantic mapping
- [`docs/ROAST_ROR.md`](docs/ROAST_ROR.md) — ART-11 RoR 計算與 smoothing 契約
- [`docs/ROAST_EVENTS.md`](docs/ROAST_EVENTS.md) — ART-12 Roast Event model 與操作規則
- [`docs/ROAST_PERSISTENCE.md`](docs/ROAST_PERSISTENCE.md) — ART-13 本機 Session 持久化、RoR 單一來源與 schema migration
- [`docs/devices/OLOMO.md`](docs/devices/OLOMO.md) — OLOMO Device Profile 規格
- [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md) — GitHub + Linear 開發流程
- [`docs/MODULES_AND_VERSIONING.md`](docs/MODULES_AND_VERSIONING.md) — reusable modules、public API、固定版本與升級規則
- [`AGENTS.md`](AGENTS.md) — Codex / coding agent 執行規則

## 目前狀態

Device / Protocol、Profile 管理與 Roast Session、曲線、RoR、事件及本機歷史已有實作。ART-50 的入豆／出豆流程與其他未合併變更仍在各自分支審查；OLOMO 實機讀取與完整烘焙驗收尚未完成。實際任務狀態以 Linear 與 GitHub PR 為準。

## 授權 / License

本專案以 [Apache License 2.0](LICENSE) 授權，著作權與第三方告知見 [`NOTICE`](NOTICE)。

Licensed under the [Apache License, Version 2.0](LICENSE). See [`NOTICE`](NOTICE) for attribution and third-party notices.
