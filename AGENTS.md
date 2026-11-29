# AGENTS.md

本文件提供 Codex / coding agent 在本 repository 執行任務時的固定規則。

## 1. 任務來源

開發工作以 Linear `Artisan Mobile` Team / Project 的 `ART-*` Issue 為準。

開始任務前：

1. 讀取指定 Linear Issue 的完整內容與驗收條件
2. 檢查 blocker / dependency
3. 讀取本 repository 的 `README.md`
4. 讀取 `docs/ROADMAP.md`
5. 讀取 `docs/DEVICE_ARCHITECTURE.md`
6. 讀取與該裝置相關的 `docs/devices/*.md`
7. 只處理該 Issue scope

如果 Issue 與文件有衝突，先指出衝突，不要自行擴張需求。

## 2. Git Workflow

- 一個 `ART-*` Issue 對應一個主要 branch / PR
- branch 必須保留 Linear identifier，例如 `art-9`
- 不在 `main` 直接進行功能開發
- PR 必須關聯對應 Linear Issue
- 不把無關 refactor 或新功能混進同一 PR
- 完成目前 Issue 後停止，不自行開始下一個 Linear Issue

## 3. 版本邊界

### v0.1

v0.1 使用 OLOMO 完成第一條設備實機路徑，但 App 核心不得綁定 OLOMO：

```text
Device Profile
  ↓
Device Driver
  ↓
Bluetooth RFCOMM Transport
  ↓
Modbus RTU Client
  ↓
Temperature Samples
```

`ART-1` ～ `ART-8` 屬於 v0.1 範圍。

### v0.2

v0.2 建立與設備解耦的烘焙核心：

```text
Standardized Sample Stream
  ↓
Roast Session Core
  ├─ Live Chart
  ├─ RoR Engine
  ├─ Roast Events
  └─ Persistence / History
```

`ART-9` ～ `ART-15` 屬於 v0.2 範圍。

Roast Session / RoR / Event / History 不得直接依賴 OLOMO、Bluetooth、Modbus 或 register。

`ART-1` ～ `ART-15` 的 UI 維持一般 Jetpack Compose + 明確 presentation model。Generative UI / OpenUI / OUI-1 / AI-generated UI / dynamic UI DSL 只屬於 `docs/ROADMAP.md` 中的未來 Research 方向，不得自行納入目前 Issue。

## 4. Device Profile / Discovery 規則

必須遵守 `docs/DEVICE_ARCHITECTURE.md`。

核心原則：

- OLOMO 是沒有既存設定時的 factory default Profile
- App 維護 `activeProfile`
- 第一次啟動時 `activeProfile = OLOMO`
- 載入新的 Device Profile 時，新 Profile 立即成為 `activeProfile`
- `activeProfileId` 必須持久化，下次啟動優先還原上次 Profile
- persisted Profile 不存在 / 無效時才 fallback OLOMO
- 搜尋裝置由目前 `activeProfile` 的 transport / discovery matcher 決定
- 不得把 `OLOMO_*` 寫成整個 App 的全域 Bluetooth 篩選條件
- Transport 不理解裝置廠牌、register、BT / ET 或 scale
- Protocol client 不理解裝置語意
- 裝置專屬 Slave / Register / scale / polling 放在 Device Profile / Driver
- 新增其他設備時，原則上不應修改既有 Bluetooth transport 或 Modbus parser

不得建立整個 App 都依賴的 `OlomoRepository` 類型架構。

## 5. OLOMO Protocol

OLOMO 已知規格以 `docs/devices/OLOMO.md` 為準。

特別注意：

- Bluetooth Classic / SPP 仍需以 `ART-8` 實機確認
- 不要硬編碼未驗證的 UUID fallback
- OLOMO 在沒有自訂通道設定時，channel 1 / Slave 1 = BT、channel 2 / Slave 2 = ET（2026-11-19 實機結論）。已保存的通道對應不要覆蓋。其他裝置不得依通道順序推定 BT / ET
- `0.1` scale 在 Protocol Freeze 前仍視為待驗證
- polling v0.1 先維持 `3000 ms`

如果實機行為與文件不同：

1. 保存 TX / RX HEX 與 error
2. 描述差異
3. 不用猜測方式把它「修到能跑」
4. 回報需要更新 Device Profile / protocol assumption 的地方

## 6. Roast Session Core

自 `ART-9` 起必須維持 domain boundary。

Roast Session 只能消費標準化 sample，例如概念上：

```text
RoastSample
├─ timestamp
├─ elapsed time
├─ channel readings
└─ source/profile metadata
```

Roast Session 不應：

- 直接開 Bluetooth socket
- 直接送 Modbus request
- 知道 OLOMO register
- 依賴 chart library
- 依賴 Room / SQLite implementation

單一 channel 缺值 / error 不應直接終止整個 Session。

## 7. RoR

`ART-11` 的 RoR engine 必須獨立於 UI / Device Driver。

- 使用實際 timestamp 計算 °C/min
- smoothing / window / span 集中配置
- 資料不足時回傳 unavailable / warm-up，不製造假值
- 對重複 timestamp、out-of-order、missing sample 有明確規則
- 不宣稱與 Artisan filter 完全一致，除非已有可驗證依據

## 8. Roast Events

`ART-12` 的 Event core 與 chart library 分離。

至少支援：

- Charge
- Turning Point
- Dry End
- First Crack Start / End
- Second Crack Start / End
- Drop
- Custom Event

事件與 sample 使用同一 Session timebase。

## 9. Persistence / History

`ART-13` 之後：

- Persistence API 與 Room / SQLite 等 implementation 分離
- Session schema 需版本化 / 可 migration
- 歷史 Session 必須保存足夠的 Profile / channel snapshot
- 即使目前 Registry 已沒有原 Profile，也應能顯示舊紀錄
- active Profile 切換不得改變既有歷史 Session metadata

## 10. Android

- Kotlin
- `minSdk 26`
- target / compile SDK 使用專案當下可用穩定版本
- Jetpack Compose
- Android 12+ 正確處理 Bluetooth runtime permission
- 不要求未使用的 permission
- 不因 Compose recomposition 或 rotation 建立重複 Bluetooth socket / Session
- blocking I/O 不得跑在 main thread
- `activeProfileId` 使用輕量本機設定儲存即可，不為此加入資料庫或雲端
- 目前 UI 必須是 deterministic Compose UI，不在 runtime 呼叫模型生成介面

## 11. Modbus

Modbus client 必須保持通用，至少支援：

- FC03 Read Holding Registers
- CRC16
- slave validation
- function validation
- byte count validation
- short frame handling
- exception response
- timeout/error propagation

CRC 在 production code 必須實際計算，不可 hard-code request CRC。

不要把 OLOMO register 或 scale 寫入通用 Modbus parser。

## 12. Tests

只要能在無真機情況測試，就必須提供 unit test。

依 Issue 範圍至少涵蓋相關部分：

- Profile schema / parser / validation / fallback
- Modbus CRC / request / response / error cases
- Roast Session lifecycle / timebase / missing channel
- RoR deterministic output / edge cases
- Roast Event CRUD / duplicate rules
- persistence serialization / migration
- ViewModel 的 loading / empty / error state

不要用 mock 掩蓋 protocol parser 的真實 byte behavior。

## 13. Debugability

Debug 資訊是功能的一部分，不是臨時程式碼。

設備層至少要能取得：

- active device profile
- connection state
- device name / MAC
- last TX / RX HEX
- response latency
- CRC result
- parsed raw value
- last error

進入 Roast Session 後，還需要可觀察：

- session state
- elapsed time
- latest normalized sample
- sample / channel error state
- RoR availability / output
- event timeline

## 14. Scope Control

沒有對應 Linear Issue 前，不自行加入：

- Firebase / Analytics
- 雲端同步 / 帳號系統
- 第二種實機 Device Driver
- 背景曲線 comparison
- CSV / Artisan import-export
- 豆單 / 庫存系統
- 火力 / 風門 / 轉速寫入
- PID / 自動控制
- Generative UI / OUI-1 / OpenUI runtime
- AI-assisted runtime UI generation
- dynamic UI DSL / AI-generated Compose

Profile capability 可以用 deterministic 規則決定畫面上顯示哪些既有 Compose 元件，但不得因此建立 Generative UI framework。若未來確實需要，另外建立 v0.3+ / Research Issue 評估。

設備控制只能在 write protocol / register map 有可靠依據後另外規劃。

## 15. 完成任務時

完成 Linear Issue 後，回報至少包含：

1. 實作摘要
2. 修改檔案
3. 測試方式與結果
4. 驗收條件逐項狀態
5. 尚未實機確認事項
6. 若產生 APK，提供 artifact/path
7. PR URL

不要自行開始下一個 Linear Issue。
