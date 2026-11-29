# Roast Event 系統

ART-12 的 event core 位於 `roast` domain package。它只接收
`RoastSessionSnapshot` 作為 session lifecycle / timebase 依據，不依賴 UI、
chart library、Bluetooth、Modbus、OLOMO 或 persistence。

## 事件模型

`RoastEvent` 包含：

- 穩定的 event id
- `RoastEventType`
- source `timestampMillis`
- 由 session start time 計算的 `elapsedMillis`
- 可選的 ET / BT 或其他 channel temperature snapshot
- 可選 note

內建事件 type：

```text
Charge / 投豆
Turning Point / 轉折點
Dry End / 乾燥結束
First Crack Start / 一爆開始
First Crack End / 一爆結束
Second Crack Start / 二爆開始
Second Crack End / 二爆結束
Drop / 出豆
```

內建事件在同一個 event store 內只能出現一次，避免重複點擊造成重複
milestone。Store 只接受 `RoastEventTypes` 提供的 canonical built-in instance，
不採信呼叫端自行建立的同名 type 或 `allowsMultiple` 值。Custom Event 以
`custom:<id>` 命名空間建立，預設允許重複，不能偽裝成 built-in id。

## 操作規則

`RoastEventStore` 的新增、更新、刪除都要求傳入的 Session 為 `RUNNING`。
事件 timestamp 不得早於 session start；elapsed time 一律由同一 start time
計算，不能由 UI 自行填入另一套時間軸。事件會依 elapsed time 排序，並透過
observer 提供 immutable list 給 chart presentation layer。

事件的自動偵測、語音辨識、裝置控制與 persistence 不在 ART-12 範圍內。
