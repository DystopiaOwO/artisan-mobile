# Roast Session Core

`RoastSession` 是設備層之上的 v0.2 domain core。它只接收標準化的
`RoastSample`，不直接依賴 OLOMO、Bluetooth、Modbus、register、圖表或本機
持久化實作。

## 標準化 sample

每筆 `RoastSample` 包含來源 timestamp 與一組通用的
`RoastChannelReading`：

- `channelId`：穩定的 channel 識別字串
- `value`：已由 driver 正規化的數值，可為 `null`
- `rawValue`：driver 收到的 raw register value，可為 `null`；不經過 scale，供 SQLite、debug detail 與 `.alog` extension 保留
- `unit`：channel 的顯示單位
- `error`：該 channel 的錯誤，可與其他 channel 的有效值同時存在

Driver 將 profile-specific reading 轉成這個模型後，Session 不再知道原始
transport、protocol 或 register 細節。

## Lifecycle 與 timebase

Session 是一次性的狀態機：

```text
IDLE → RUNNING → STOPPED
```

- `start()` 記錄 start time 與啟動當下的 Profile metadata snapshot。
- `accept(sample)` 只在 `RUNNING` 時收 sample，並以
  `max(0, sample.timestampMillis - startTimeMillis)` 計算 elapsed time。
- sample 依接收順序保存；缺值或 channel error 不會中止 Session。
- `stop()` 記錄 end time，並以 stop time 與最後 sample elapsed time 的較大值
  作為 Session elapsed time。
- `STOPPED` 後不再接受 sample，也不能重新啟動同一個 Session。

## Profile metadata

Session 只保存呼叫端提供的 `profileId` 與 `profileVersion`，不持有
`DeviceProfile` 或 registry 參照。這讓後續 persistence / history 可以保存
啟動當下的身份快照，不受目前 active Profile 是否仍存在影響。App 在 Session
start 時以完整 active Profile 內容產生穩定的 SHA-256 revision fingerprint；
這不是 `DeviceProfileJsonCodec` 的 JSON schema version。

## UI observation

`RoastSessionViewModel` 持有 Session instance，`MonitorScreen` 觀察 immutable
`RoastSessionSnapshot`，目前顯示 lifecycle、Profile metadata、最新 sample 與
sample count。ART-10 的即時曲線另外以 presentation model 消費這個 snapshot；
RoR、事件與永久儲存分別由 ART-11～ART-13 處理。
