# Artisan Mobile Roadmap

本文件描述目前已在 Linear `Artisan Mobile` Team / Project 規劃的開發路線。

> 實際任務狀態、優先級與依賴以 Linear 為準；本文件用來保存版本目標、模組邊界與 Issue 之間的設計關係。

## Roadmap 原則

- 一個可獨立驗收的功能對應一個 `ART-*` Issue。
- 不把未來功能順手塞進目前 PR。
- Device / Transport / Protocol 與 Roast Session / UI 分層。
- OLOMO 是第一個內建 factory-default Profile，不是 App 核心唯一支援設備。
- v0.1 先完成設備接入、Profile 管理與 OLOMO 實機驗證。
- v0.2 再建立真正的烘焙工作流程：Session、曲線、RoR、事件、保存與歷史檢視。
- `ART-1` ～ `ART-15` 維持 deterministic Android / Compose 架構，不導入 Generative UI、OUI-1、OpenUI runtime 或 AI 動態生成介面。

---

## v0.1 — OLOMO Bluetooth/Modbus PoC

### 版本目標

建立 Android 端通用 Device Profile / Transport / Protocol 基礎，以 OLOMO 完成第一條實機 end-to-end path：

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

### Issues

| Issue | 內容 |
| --- | --- |
| `ART-1` | Android 專案骨架、Bluetooth 權限與 Device Profile 基礎 |
| `ART-2` | Bluetooth Classic SPP 連線與重連 |
| `ART-3` | Modbus RTU FC03 與 CRC16 |
| `ART-4` | OLOMO 雙通道 polling 與溫度縮放 |
| `ART-5` | PoC 主畫面與 Debug 面板 |
| `ART-6` | 本機 Device Profile Loader 與 Registry hydration |
| `ART-7` | Device Profile 管理與本機匯入 UI/UX |
| `ART-8` | OLOMO 實機 End-to-End 驗收與 Protocol Freeze |

### Profile 路徑

```text
ART-1
  ↓
ART-6
  ↓
ART-7
```

Profile 行為：

```text
第一次啟動
→ 使用內建 OLOMO Profile

載入 / 切換其他 Profile
→ 該 Profile 成為 activeProfile
→ 保存 activeProfileId

下次啟動
→ 還原上次 activeProfile

Profile 不存在 / 損毀 / 無效
→ fallback OLOMO
```

### OLOMO 實機 Gate

`ART-8` 是 v0.1 的實機收尾 Gate。無自訂設定時 Slave 1 = BT、Slave 2 = ET（ART-67）。下列設備行為目前仍屬推定：

- Android 標準 SPP / RFCOMM 實機連線
- Modbus RTU 雙 channel 長時間 polling
- raw value → °C 的 scale
- reconnect / timeout / malformed response 行為
- Debug TX / RX / latency / CRC / raw / scaled data

實機確認後，更新 `docs/devices/OLOMO.md`；無法確認的項目保留 unknown，不以推測補值。

---

## v0.2 — Roast Session & Core Roasting Features

### 版本目標

將設備提供的標準化 sample stream 轉成可實際使用的烘焙工作流程。

```text
Device Driver
    ↓
Standardized Sample Stream
    ↓
Roast Session Core
    ├─ Live Chart
    ├─ RoR Engine
    ├─ Roast Events
    └─ Persistence
           ↓
       History View
```

Roast Session Core 不得直接依賴 OLOMO、Bluetooth、Modbus 或 register。

### `ART-9` — Roast Session Core 與標準化 Sample Stream

建立後續所有烘焙功能的共同資料來源：

- 通用 sample / channel reading model
- Session lifecycle
- start / stop / elapsed time
- session timebase
- sample stream
- Device Profile metadata snapshot
- 單 channel 缺值不終止 Session

### 可平行開發功能

`ART-9` 完成後，可將下列工作拆開進行：

| Issue | 內容 |
| --- | --- |
| `ART-10` | 即時 ET / BT 烘焙曲線 |
| `ART-11` | RoR 計算引擎與 smoothing 策略 |
| `ART-12` | Roast Event 系統 |
| `ART-13` | Roast Session 本機持久化 |

### `ART-10` — 即時 ET/BT 烘焙曲線

- X 軸：Roast elapsed time
- Y 軸：Temperature
- ET / BT 由 semantic mapping 提供
- 缺值不破壞 timeline
- 長時間 sample 效能需可接受
- Chart layer 不直接存取 Device Driver / Modbus / Bluetooth

### `ART-11` — RoR Engine

- ET / BT Rate of Rise
- 單位 °C/min
- 以實際 timestamp 計算
- smoothing / window / span 可配置
- warm-up / insufficient-data 狀態明確
- deterministic unit tests
- 不宣稱與 Artisan filter 完全一致，除非已有可驗證依據

### `ART-12` — Roast Events

至少支援：

- Charge
- Turning Point
- Dry End
- First Crack Start / End
- Second Crack Start / End
- Drop
- Custom Event

事件使用與 sample 相同的 Session timebase，核心不依賴 chart library。

### `ART-13` — Roast Session Persistence

保存至少：

- Session metadata
- Profile id / version snapshot
- Channel metadata
- Sample 時間序列
- Roast Events
- 可重建 RoR 所需資料

Persistence implementation 與 UI / Roast Session Core 隔離，並保留 schema version / migration 策略。

### `ART-14` — 烘焙歷史與歷史曲線檢視

基於已保存 Session：

- 歷史清單
- ET / BT 曲線
- RoR
- Roast Events
- 不需要實機連線
- 即使原 Device Profile 已移除，也可依 Session snapshot 顯示既有資料

### `ART-15` — v0.2 整合驗收與 Release APK

作為 v0.2 Release Gate：

- 完成一次真機完整烘焙流程
- 至少 60 分鐘長時間 Session 測試
- 前景 / 背景 / rotation / recomposition 不建立重複連線或 Session
- reconnect 行為明確
- App 重啟後歷史資料可重建
- active Profile 與歷史 Session metadata 不互相污染
- unit / integration tests 通過
- 產生可安裝 Release APK

---

## 依賴概觀

```text
v0.1

ART-1 ─→ ART-6 ─→ ART-7
  │
  ├──→ ART-2
  └──→ ART-3
          │
ART-2/3 ──┴─→ ART-4 ─→ ART-5
                  │
ART-2/3/4/5 ──────┴─→ ART-8


v0.2

ART-4
  ↓
ART-9
  ├─→ ART-10
  ├─→ ART-11
  ├─→ ART-12
  └─→ ART-13
          │
ART-10/11/12/13
          ↓
        ART-14
          ↓
        ART-15
```

`ART-8` 是 v0.1 的 OLOMO 實機 release gate，但不應讓 Roast Session Core 綁定 OLOMO；`ART-9` 只依賴標準化 sample stream 的契約。

---

## v0.3 之後（方向，尚未細拆）

目前只保留方向，等 v0.2 中段再依實際使用情況拆 Issue：

- 背景曲線 / reference roast 疊圖
- 多批次 roast comparison
- CSV export
- Artisan profile / roast data import-export
- 豆種 / 批次 / roast metadata 管理
- Profile editor
- 第二種以上實機 Device Driver
- 更多 Transport（BLE / USB Serial / TCP 等）
- 裝置控制能力（火力 / 風門 / 轉速）

### Research / 前瞻性方向

以下只列為研究方向，**不屬於目前 `ART-1` ～ `ART-15` 開發範圍，也不應為此修改現行架構或 Issue scope**：

- Profile-driven Dynamic UI
- AI-assisted Device Profile generation
- validated UI / Profile DSL
- OpenUI / OUI-1 類型的 Generative UI runtime 概念評估

目前 UI 維持一般 Jetpack Compose + 明確的 presentation model，由 Device Profile / capability 以 deterministic 規則決定可呈現功能；不在手機端即時生成 UI，也不導入大型 Generative UI 模型。

如果未來支援大量不同設備、不同 capability 後確實產生需求，再另外開 Research / v0.3+ Issue 評估，不回填到 v0.1 / v0.2。

設備寫入與 PID / 自動控制必須等到各設備 write protocol / register map 有可靠依據後再規劃，不從 read-only Profile 推測。
