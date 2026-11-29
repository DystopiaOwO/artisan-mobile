# Development Workflow

本專案以 **Linear 管需求、GitHub 管程式碼**。

目標是讓每個工作都可以獨立驗收、獨立 review，避免把大量需求塞進單一 branch / PR。

完整版本與 Issue 路線見 [`ROADMAP.md`](ROADMAP.md)。

## 1. Linear

Linear Team / Project：

```text
Artisan Mobile
```

Issue prefix：

```text
ART-
```

每個 Issue 必須有：

- 明確目標
- 可驗收條件
- 已知限制
- 必要依賴
- Out of Scope

如果功能無法在一個 PR 中清楚驗收，應拆成多個 Issue。

## 2. Branch

一個 Linear Issue 對應一個主要 branch。

命名優先使用 Linear 自動產生格式，例如：

```text
art-6
art-9
art-10
```

若需要描述，可使用：

```text
art-9/roast-session-core
```

但 Issue identifier 必須保留。

不要在同一 branch 混入其他未關聯 Issue。

## 3. Commit

Commit 要描述實際變更，不使用無意義訊息，例如：

```text
fix
update
changes
```

建議：

```text
feat: load local device profiles
feat: add roast session lifecycle
feat: render live roast chart
fix: validate Modbus response CRC
refactor: separate roast session from device driver
test: add RoR edge-case coverage
docs: update v0.2 roadmap
```

若適合，可在 commit body 或 PR 中關聯 `ART-x`。

## 4. Pull Request

每個功能 Issue 原則上使用一個 PR。

PR 必須包含：

- 對應 Linear Issue
- 本次做了什麼
- 如何測試
- 驗收條件完成狀態
- 尚未驗證的實機項目
- 明確列出 Out of Scope

不要因為「順手」擴張 scope。

## 5. Review / Merge

建議流程：

```text
Linear Issue
    ↓
Codex 實作
    ↓
GitHub PR
    ↓
GPT / 人工 Code Review
    ↓
Codex 修正
    ↓
Review 通過
    ↓
Merge
    ↓
Linear Issue Done
```

若 review 發現的是新功能需求，而不是本 Issue 缺陷，優先建立新的 Linear Issue，不要把原 PR 無限擴張。

## 6. v0.1 開發路線

v0.1 milestone：

```text
v0.1 — OLOMO Bluetooth/Modbus PoC
```

Issue 範圍：`ART-1` ～ `ART-8`。

主要路徑：

```text
ART-1 ─→ ART-6 ─→ ART-7
  │
  ├──→ ART-2
  └──→ ART-3
          │
ART-2/3 ──┴─→ ART-4 ─→ ART-5
                  │
ART-2/3/4/5 ──────┴─→ ART-8
```

### ART-1

Android 專案骨架、Bluetooth 權限、Device Profile 基礎與 active-profile 狀態管理。

### ART-2

Bluetooth Classic RFCOMM / SPP transport。Transport 保持通用，不知道 OLOMO。

### ART-3

獨立、通用的 Modbus RTU FC03 / CRC16 parser 與 unit tests。

### ART-4

整合 Device Profile + transport + protocol；用 OLOMO Profile 完成雙 slave polling。

### ART-5

建立 PoC 主畫面與 Debug panel。

### ART-6

建立本機 JSON Device Profile Loader、schema / parser / validation 與 Registry hydration。

### ART-7

建立 Device Profile 管理 / 本機匯入 UI，使用 ART-6 Loader API。

### ART-8

OLOMO 實機 End-to-End 驗收與 Protocol Freeze。確認 SPP、BT/ET mapping、scale、長時間 polling 與 reconnect。

## 7. v0.2 開發路線

v0.2 milestone：

```text
v0.2 — Roast Session & Core Roasting Features
```

Issue 範圍：`ART-9` ～ `ART-15`。

```text
ART-4
  ↓
ART-9 Roast Session Core
  ├─→ ART-10 Live ET/BT Chart
  ├─→ ART-11 RoR Engine
  ├─→ ART-12 Roast Events
  └─→ ART-13 Persistence
          │
ART-10/11/12/13
          ↓
        ART-14 History
          ↓
        ART-15 Release Gate
```

### ART-9 — Roast Session Core

建立與設備解耦的標準化 sample stream、Session lifecycle、timebase 與 metadata snapshot。

`ART-9` 不得直接依賴：

- OLOMO
- Bluetooth
- Modbus
- register
- chart library
- persistence implementation

### ART-10 — Live Chart

只消費 Roast Session / presentation model，顯示 ET / BT 溫度時間序列。

### ART-11 — RoR Engine

獨立計算 ET / BT °C/min RoR；smoothing / span 為可配置算法參數，不散落在 UI。

### ART-12 — Roast Events

建立 Charge、TP、Dry End、FC、SC、Drop 與 Custom Event model / workflow，與 sample 使用相同 timebase。

### ART-13 — Persistence

建立本機 Roast Session 儲存層，保存 samples、events 與 Profile snapshot，並有 schema version / migration 策略。

### ART-14 — History

不連實機即可開啟歷史 Session、曲線、RoR 與 events。歷史顯示不得依賴目前 Profile Registry 仍存在相同 Profile。

### ART-15 — Release Gate

完成 v0.2 整合、長時間 Session、reconnect、重啟後 history 驗證及 Release APK。

這個 Issue 用來做整合與 release 驗收，不用來偷偷補做前置 Issue 未完成的大型功能。

## 8. Architecture Boundary

專案核心分層：

```text
UI / Presentation
 ↓
Roast Session / Roast Engine
 ↓
Device Session
 ↓
Profile Registry / Active Profile Store
 ↓
Roaster Device Driver
 ↓
Protocol Client
 ↓
Transport
```

### Profile Registry / Active Profile Store

負責：

- 內建 OLOMO Profile
- Profile Registry
- Profile loader hydration
- `activeProfileId`
- active Profile 的保存與還原
- fallback OLOMO

規則：

```text
沒有既存設定 → OLOMO
載入新 Profile → 新 Profile 成為 active + persisted default
手動切換 Profile → 新選擇成為 active + persisted default
下次啟動 → 還原 persisted active Profile
失效 → fallback OLOMO
```

### Transport

只負責底層連線與 raw bytes，不理解：

- 裝置品牌
- Profile semantic
- Modbus register 意義
- BT / ET
- RoR

### Protocol Client

只負責協議 framing / validation，不理解裝置語意。

### Device Driver

把 Device Profile、Protocol 與 Transport 組合成標準化 sample stream。

### Roast Session / Roast Engine

只消費標準化 sample stream，不直接操作 Device Driver 的 register / Bluetooth socket。

負責：

- Session lifecycle
- elapsed time / timebase
- normalized samples
- semantic channel mapping
- RoR
- events
- roast state / derived metrics

### Persistence

只儲存 Roast Session domain data，不讓 UI 綁死 Room / SQLite 等具體 implementation。

## 9. Testing

可以不接真機測試的部分，必須優先自動化。

至少涵蓋：

- Profile schema / parser / validation
- active-profile restore / fallback
- Modbus CRC / framing / error cases
- Roast Session lifecycle / timebase
- missing channel / malformed sample handling
- RoR deterministic calculation / edge cases
- Roast Event CRUD / duplicate rules
- persistence serialization / migration

真機驗收則由 `ART-8` 與 `ART-15` 集中處理。

## 10. Scope Control

沒有對應 Linear Issue 前，不自行加入：

- 雲端帳號 /同步
- Firebase / Analytics
- 第二種實機 Device Driver
- 自動 PID / 控制
- 火力 / 風門 / 轉速寫入
- 背景曲線比較
- Artisan import/export
- CSV export
- 豆單 / 庫存

如果實作過程發現確實需要，先新增或調整 Linear Issue，再進行。
