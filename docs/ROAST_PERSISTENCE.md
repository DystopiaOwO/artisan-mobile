# Roast Session 本機持久化

ART-13 保存已完成的 Roast Session，供後續歷史功能載入；本層不依賴
OLOMO、Bluetooth、Modbus、Room、SQLite、Compose 或任何 UI。

## API 與資料邊界

`RoastSessionRepository` 是 Roast Session Core 與儲存實作之間的唯一介面。
目前的 `RoastSessionFileRepository` 以每筆 Session 一個檔案保存到 app 的
internal files directory；未來可以替換成 Room 或其他本機 implementation，
不需要修改 Session、事件或 UI model。

保存單位是 `RoastSessionRecord`：

- `sessionId`
- STOPPED Session snapshot：start/end time、duration (`elapsedMillis`)、profile
  id 與 active Profile content fingerprint revision snapshot、sample time series
- `channelMetadata`：每個 channel 的 id 與 unit
- `events`：事件 id/type/timestamp/elapsed、temperature snapshot、note

只允許保存有 profile、start/end time 且狀態為 `STOPPED` 的完整 Session。Sample
仍依 Session 原本的接收順序保存；缺值與 channel error 也會保存。

## RoR 的單一來源

不保存任何 RoR point 或 smoothing 後的數值。Samples 是唯一的原始資料來源；
載入後由 ART-11 `RoastRateOfRiseCalculator` 依呼叫端選定的
`RoastRateOfRiseConfig` 重算。這避免保存的 RoR 與原始 samples 分歧，也讓
ART-14 能在不連接實機的情況下重建曲線與 RoR。

## Schema 與 migration

目前 `CURRENT_SCHEMA_VERSION = 2`，檔案格式是 dependency-free 的 UTF-8
line-oriented record；文字欄位使用 URL-safe Base64，避免中文、換行或特殊字元
破壞欄位分隔。

Schema v1 的歷史資料若沒有明確的 `channelMetadata`，載入時會從 samples
第一次出現的 channel id/unit 推導；v1 事件沒有
`typeAllowsMultiple` 欄位，事件 type 會以 canonical built-in 或 custom
namespace 重建。載入結果是目前的 domain model，不會把舊版欄位暴露給呼叫端。
未知的額外欄位會忽略，未來可用 additive migration；高於目前版本的資料會
拒絕載入，避免錯誤解讀尚未支援的格式。

## 寫入失敗與重啟

`save()` 回傳 `RoastSessionSaveResult`，I/O、序列化或目錄錯誤不會向外拋出，
因此完成烘焙時可以 best-effort 保存而不阻斷 live roast flow。檔案先寫入同一
目錄的暫存檔，再以 atomic move（不支援時 fallback 到 replace move）取代目標檔。
讀取時損壞的單筆檔案會略過，其他健康 Session 仍可列出。

ART-13 不包含歷史清單 UI、曲線 UI、匯出、雲端同步、帳號或豆種庫；這些留給
後續 Issue。
