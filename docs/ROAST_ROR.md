# RoR 計算引擎

ART-11 的 RoR engine 位於 `roast` domain package，輸入是
`RoastSessionSnapshot` 與指定的標準化 channel，輸出為每個 channel 的
`RoastRateOfRiseSeries`。它不依賴 UI、chart、Bluetooth、Modbus、OLOMO 或
任何 persistence implementation。

## 算法

每個 channel 各自維護一個 trailing valid-observation window：

- `windowSize`：最多保留幾筆有效 observation。
- `spanMillis`：最早 observation 到目前 observation 的最大時間跨度。
- window 內以 source `timestampMillis` 作為 x，溫度作為 y，使用線性回歸斜率。
- 斜率乘以 `60_000`，輸出單位為 `°C/min`。

這是本專案可測試的 deterministic smoothing 定義，不宣稱等同 Artisan 的
特定 filter 行為。

## 狀態與邊界

- 少於兩筆有效 observation：`WARM_UP`，不產生假 RoR。
- 缺少 channel、value 為 null 或 reading 有 error：`UNAVAILABLE`，清空該
  channel 的 window，下一筆有效資料重新 warm up。
- duplicate timestamp：`DUPLICATE_TIMESTAMP`；out-of-order timestamp：
  `OUT_OF_ORDER_TIMESTAMP`。兩者都清空 window；timestamp high-water mark
  不倒退，後續必須收到更新的 timestamp 才能重新累積。
- ET / BT 分開計算，因此單一 channel 缺值不會清除另一 channel 的 window。

`RoastRateOfRisePoint` 同時保存 source timestamp、Session elapsed time、RoR
值與狀態，UI 只需消費這個結果，不自行重算。
