# Device Profile JSON Schema v1

Artisan Mobile 的本機 Profile 使用 versioned JSON。Android 啟動時會掃描
`filesDir/device-profiles/*.json`；檔案必須通過 parser 與欄位 validation，才會註冊到
`DeviceProfileRegistry`。

## Example

```json
{
  "schemaVersion": 1,
  "id": "sample-roaster",
  "displayName": "Sample Roaster",
  "transport": {
    "kind": "BLUETOOTH_CLASSIC_SPP",
    "serviceUuid": "00001101-0000-1000-8000-00805F9B34FB"
  },
  "discovery": {
    "namePrefix": "SAMPLE_"
  },
  "protocol": {
    "kind": "MODBUS_RTU",
    "responseTimeoutMs": 400
  },
  "channels": [
    {
      "id": "channel-1",
      "slaveId": 1,
      "registerAddress": 4096,
      "quantity": 1,
      "scale": 0.1,
      "unit": "°C"
    }
  ],
  "pollingIntervalMs": 3000
}
```

## Validation

- `schemaVersion` 目前必須是 `1`。
- `id`、`displayName`、transport/protocol kind 與 service UUID 必須有效。
- `slaveId` 必須介於 `1..247`；register address 必須介於 `0..65535`。
- `quantity` 必須介於 `1..125`；channel ID 不可重複。
- `responseTimeoutMs` 與 `pollingIntervalMs` 必須大於零；scale 必須是 finite number。
- `channels` 至少包含一個 channel。
- `olomo` 由內建 OLOMO profile 保留，不可由本機 JSON 覆蓋。

啟動 hydration 會略過無效檔案並保留 failure source/error，然後由 persisted
`activeProfileId` 還原 active profile；若不存在或無效，會 fallback 到內建 OLOMO。
載入新檔案時則透過 `DeviceProfileHydrator.loadAndActivate` 立即註冊並切換 active profile。
