# Artisan Mobile App Architecture（ART-20）

ART-20 把原本集中在 `MonitorScreen` 的主選單、設備、烘焙、歷史與 Debug 拆成獨立責任。這是 presentation / data boundary 的重構，不改變 OLOMO 的 Bluetooth Classic SPP + Modbus RTU read-only protocol contract。

## 畫面責任

```text
HOME
├─ ROAST_PREP ──> ROAST_WORKSPACE ──> ROAST_COMPLETE
├─ DEVICE_MONITOR
├─ HISTORY_LIST ──> HISTORY_DETAIL
└─ SETTINGS (Profile + Light/Dark/System)
```

### HOME

只顯示目前 Session 狀態與功能入口。IDLE / STOPPED 顯示「開始烘焙」，RUNNING 顯示「繼續烘焙」。不顯示完整曲線、Debug、Channel mapping 或匯出。

### DEVICE_MONITOR

只處理：

- Bluetooth 權限、paired device、connect/disconnect/reconnect
- active Profile
- 即時 channel reading
- ET / BT / OTHER semantic mapping
- Debug telemetry

不顯示 Roast Session start/stop、RoR、烘焙事件、曲線或 `.alog`。

### ROAST_PREP

要求豆子名稱，並顯示目前裝置、Profile、connection state。開始時先建立 SQLite RUNNING Session，成功後才把該 snapshot restore 進 ViewModel 中的 one-shot `RoastSession`。

### ROAST_WORKSPACE

第一層：狀態、elapsed、主要 channel、主要曲線。

第二層：RoR、事件、其他 channel、reading errors。

第三層 raw/debug 不放在工作區；到 Device Monitor 或歷史詳細資料查看。

Android Back /「返回主選單」只離開工作區，不會呼叫 `RoastSession.stop()`。HOME 依 RUNNING 狀態提供「繼續烘焙」。

### ROAST_COMPLETE

只有 STOPPED Session 會進入。顯示曲線、RoR、events、Profile/channel/device detail，並提供使用者觸發式 `.alog` 本機保存、SAF 資料夾保存與 Android Sharesheet。

### HISTORY

清單只顯示日期、豆名、duration、Profile；詳細頁才載入完整 samples/readings/RoR/events/Profile snapshot，以及 `.alog` 操作。

## Presentation / data dependency

```text
Compose screen
  -> ArtisanAppActivity presentation coordinator
  -> RoastJournalRepository interface
  -> SQLiteRoastJournalRepository
  -> Android SQLite
```

Compose screen 不引用 `SQLiteDatabase`、`SQLiteOpenHelper`、Cursor、table name 或 SQL。

Room 曾納入評估；ART-20 v1 使用 Android framework `SQLiteOpenHelper`，理由是目前資料層可以直接由既有 Kotlin/Android toolchain 完成，不需只為 persistence 新增 KSP/compiler plugin。`RoastJournalRepository` 已是可替換 boundary，之後若切 Room，不需要修改 screen 或 `RoastSession` domain。

## RUNNING recovery

ART-13 的 `RoastSessionRecord` 維持 STOPPED-only archive invariant。ART-20 不放寬它，而是新增 `RoastJournalRepository`：

```text
begin(RUNNING metadata/profile/channel snapshot)
appendSample(...)
upsertEvent(...)
finish(STOPPED snapshot)
loadRunning()
listCompleted()
```

Process death 後：

1. `loadRunning()` 取得唯一未完成 Session。
2. `RoastSession.restore()` 只允許 RUNNING snapshot restore 到 IDLE instance。
3. `RoastEventStore.restore()` 重建事件 timeline。
4. 使用 Session 保存的完整 DeviceProfile JSON 作為該 RUNNING Session 的 driver profile；不依賴目前 Registry 仍存在相同 revision。
5. HOME 顯示「繼續烘焙」。

這避免目前 Profile 被刪除／修改後，以錯誤 register、scale 或 polling 設定繼續寫入舊 Session。

## Channel semantics

沒有自訂設定時，內建 OLOMO profile 依 2026-11-19 實機結論，將
`channel-1`／Slave 1 對應 BT（豆溫），`channel-2`／Slave 2 對應 ET（環境溫／爐溫）。
廠商 Artisan 設定檔的輸入編號相反，只留作歷史對照。已寫入
`channel-semantic-mapping` 的角色優先於這個預設。
其他 profile 的 generic channel 仍保持 OTHER，必須由使用者在 Device Monitor 選定。

Session start 會 snapshot semantic mapping。RUNNING 途中修改 mapping 只影響未來 Session，不重寫目前 Session 的歷史語意。
