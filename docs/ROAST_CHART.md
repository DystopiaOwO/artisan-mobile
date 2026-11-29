# 即時烘焙曲線

ART-10 的 `RoastChart` 是 Roast Session 上方的 presentation layer。它只消費
`RoastSessionSnapshot` 與 `RoastChartChannelDefinition`，不直接引用 Bluetooth、
Modbus、OLOMO 或 register。

## 語意 mapping

曲線定義由畫面 coordinator / Profile mapping 提供 `channelId`、顯示名稱與單位。
沒有自訂設定時，內建 OLOMO profile 依 2026-11-19 實機結論顯示
`豆溫（BT）`（channel 1／Slave 1）與 `爐溫（ET）`（channel 2／Slave 2）。
其他 profile 仍需明確名稱或使用者 mapping，不依通道位置猜測。

## 時間軸與缺值

- X 軸使用 Session sample 的 `elapsedMillis`。
- Y 軸使用目前可用 reading 的溫度範圍，並留出基本上下邊界。
- 缺值、timeout 或 channel 缺席會保留該 sample 的 X 軸位置，並中斷該條
  曲線；不以零或前一筆資料偽造溫度。
- 最新 Session elapsed time 與各曲線目前 sample 的值會顯示在曲線區域。

## 長時間 Session

`RoastChartModelFactory` 將每個 series 限制在最多 600 個繪製點，同時保留
完整的 Session elapsed range、第一個點與最後一個點。原始 sample 仍由
`RoastSession` 管理，這個限制只作用於繪圖 presentation model。
