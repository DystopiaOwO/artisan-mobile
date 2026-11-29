# Artisan `.alog` Export（ART-20）

ART-20 不把 `.roast-session` 改副檔名。Exporter 的格式依據來自官方 `artisan-roaster-scope/artisan` repository：

- validation commit: `58be9351f258240575b50948a18ffde0d8b2cab7`
- official fixtures:
  - `src/test/sanity/data/artisan/profile2.alog`
  - `profile3.alog`
  - `profile4.alog`
- `profile2.alog` 記錄 `version = '3.2.1'`
- official `artisanlib.util.serialize()` 使用 `repr(dict)` 寫檔
- official reader 使用 `ast.literal_eval()`
- official MIME declaration: `application/x-artisan-alog`
- official source mapping: `temp1 = ET`, `temp2 = BT`
- standard `timeindex` order: CHARGE, DRYe, FCs, FCe, SCs, SCe, DROP, COOL

因此 ART-20 的 initial export target 是 **Artisan 3.2.1-compatible Python literal dictionary**。

## Export gate

Exporter only accepts `STOPPED` sessions. It also requires exactly one persisted ET channel and one persisted BT channel using Celsius units. Generic OLOMO `Channel 1/2` is never guessed as ET/BT. Missing/ambiguous mapping produces an explicit export error and no success UI.

## Standard Artisan fields

ART-20 writes standard fields including:

- version / recording metadata
- `title` / `beans`
- roast date/time/epoch/timezone
- `roastUUID` = Session ID
- `timex` = elapsed seconds
- `temp1` = ET
- `temp2` = BT
- `timeindex` for verified standard roast events
- standard special-event arrays (initially empty unless a verified mapping is available)
- common display/default fields required by the official fixture family

A missing/error temperature point is emitted as `-1.0` in the standard ET/BT arrays while the exact value/error remains preserved in the mobile extension.

## No silent data loss

Not every Artisan Mobile field has a verified standard Artisan 3.2.1 slot. Those fields are preserved under an additive top-level `artisan_mobile` dictionary instead of being dropped or forced into an unrelated standard field.

The extension contains:

- Session ID and bean name
- exact start/end/elapsed milliseconds
- Profile id + content fingerprint revision
- complete DeviceProfile JSON
- device name/address
- every channel: id, unit, semantic role, primary flag, ordinal
- every sample timestamp/elapsed
- every reading value/unit/error
- current sample-level TX/RX/latency/CRC/debug error when available
- every roast event: id/type/display name/timestamp/elapsed/note
- every event temperature snapshot
- format validation target + official source commit + MIME

Unknown/additive dictionary keys remain valid Python literal data and do not change the standard ET/BT/timeindex keys used by desktop Artisan.

## Generation / saving / sharing

`.alog` content is generated only after the user presses an export/share action on:

- ROAST_COMPLETE (STOPPED only), or
- HISTORY_DETAIL.

It is never generated automatically on Stop.

### Local save

Uses Android `ACTION_CREATE_DOCUMENT` through `ActivityResultContracts.CreateDocument` with MIME `application/x-artisan-alog`.

### Google Drive / document provider

Uses Storage Access Framework `ACTION_OPEN_DOCUMENT_TREE`. The first selection can use the installed Google Drive document provider and interactive account UI. The app persists URI permission and remembers the tree URI. Later saves attempt one-click `DocumentsContract.createDocument()` in that folder. If the provider/permission is no longer valid, the saved destination is cleared and the user selects a folder again.

No Google Drive SDK, cloud account database, background sync, or `INTERNET` permission is added.

### Share

Creates the user-requested `.alog` in `cacheDir/alog-exports`, exposes it through `FileProvider`, and launches Android `ACTION_SEND` / Sharesheet with the correct MIME type. LINE/Facebook are ordinary system share targets when installed; no LINE/Facebook SDK is linked.

Cancelling Sharesheet does not delete the generated cache file.

## Remaining runtime compatibility validation

Unit tests lock the expected Python-literal keys, ET/BT mapping, `timeindex`, mobile extension retention and STOPPED/mapping gates. Final release validation should additionally open a generated file in the targeted desktop Artisan version (3.2.1 baseline, or a later explicitly selected version) before declaring cross-version compatibility beyond the official fixture/source contract above.
