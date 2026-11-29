# Roast SQLite Storage（ART-20）

Database: `artisan-mobile.db`

Schema version: **2**

ART-20 是專案第一次正式把 RUNNING Roast Session 落到 SQLite；database v1 是 initial schema。v2 新增 `roast_readings.raw_value`，保留 Modbus register 尚未套用 Profile scale 前的整數值。`SQLiteOpenHelper.onUpgrade()` 使用明確 version step；未來 schema 必須逐版 migration，不允許 destructive fallback。

舊 ART-13 `.roast-session` file model 不自動假裝成完整 ART-20 record：舊格式缺豆子名稱、完整 DeviceProfile JSON、device identity、ET/BT semantic snapshot 與 sample debug，直接搬移會違反「不可靜默丟失／捏造資料」原則。若未來要提供 legacy import，必須做成顯式 migration/import flow 並標示缺失欄位。

## Schema

### `roast_sessions`

- `session_id TEXT PRIMARY KEY`
- `status TEXT NOT NULL` (`RUNNING` / `STOPPED`)
- `bean_name TEXT NOT NULL`
- `start_time_ms INTEGER NOT NULL`
- `end_time_ms INTEGER NULL`
- `elapsed_ms INTEGER NOT NULL`
- `profile_id TEXT NOT NULL`
- `profile_version TEXT NOT NULL`
- `device_name TEXT NULL`
- `device_address TEXT NULL`
- `created_at_ms INTEGER NOT NULL`
- `updated_at_ms INTEGER NOT NULL`

Only one RUNNING row is allowed by repository invariant. `begin()` checks before insert; `finish()` changes the row to STOPPED.

### `profile_snapshots`

- `session_id TEXT PRIMARY KEY/FK`
- `profile_json TEXT NOT NULL`

Stores the complete DeviceProfile snapshot: transport, service UUID, discovery, protocol/timeout, all Modbus channel metadata, scale/unit and polling interval.

### `channel_metadata`

- `(session_id, channel_id)` composite PK
- `unit`
- `semantic_role` (`ET` / `BT` / `OTHER`)
- `is_primary`
- `ordinal`

The semantic role is a Session-start snapshot, not a mutable reference to the current Profile settings.

### `roast_samples`

- auto-increment `id`
- `session_id` FK
- `ordinal` (unique per Session)
- `timestamp_ms`
- `elapsed_ms`
- `tx_hex NULL`
- `rx_hex NULL`
- `response_time_ms NULL`
- `crc_valid NULL`
- `debug_error NULL`

The current driver exposes one aggregate debug snapshot per `ModbusSample`, not a guaranteed TX/RX pair per channel. ART-20 therefore stores this truthfully at sample level. It does **not** duplicate the same frame onto every `roast_readings` row. If the driver later exposes per-reading transaction telemetry, add a versioned schema migration rather than reinterpreting v1 columns.

### `roast_readings`

- `(sample_id, channel_id)` composite PK
- `value REAL NULL`
- `raw_value INTEGER NULL`（設備回傳的 raw register value）
- `unit TEXT NULL`
- `error TEXT NULL`

Missing value and error remain distinct from a successful numeric reading.

### `roast_events`

- `(session_id, event_id)` composite PK
- canonical/custom `type_id`
- `display_name`
- `allows_multiple`
- `timestamp_ms`
- `elapsed_ms`
- `note NULL`

### `event_temperature_snapshots`

- `(session_id, event_id, channel_id)` composite PK
- `value REAL NOT NULL`
- FK to `roast_events` with cascade delete

## Write lifecycle

```text
ROAST_PREP
  -> RoastJournalRepository.begin()
  -> row status RUNNING

polling sample
  -> RoastSession.accept()
  -> appendSample() transaction

App event
  -> RoastEventStore.addEvent()
  -> upsertEvent() transaction

Stop
  -> RoastSession.stop()
  -> finish(expected event timeline reconciliation)
  -> row status STOPPED
```

A SQLite write failure does not fabricate success. Live UI can continue receiving samples, but the presentation coordinator keeps completion pending and exposes a retry action. `finish()` reconciles the in-memory event timeline in the same transaction and verifies sample/event completeness before changing the row to STOPPED. STOPPED `.alog` export reads the completed SQLite record, not transient Monitor UI state.

## Migration

`v1 -> v2` runs `ALTER TABLE roast_readings ADD COLUMN raw_value INTEGER`. Existing readings remain valid with `NULL`; new readings preserve raw values when the driver provides them.
