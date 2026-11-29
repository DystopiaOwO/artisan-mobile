# Artisan Mobile Design and v0.1 Architecture Baseline

This document is the architecture contract for Artisan Mobile v0.1. It records the
verified direction from ART-1 through ART-6 and defines the boundaries that future
implementation and code review must preserve.

It is intentionally a design baseline, not a claim that every future layer or UI
surface already exists. The current v0.1 app uses a native Android `Activity` as
the presentation coordinator. A future ViewModel, Compose UI, theme foundation,
or roast-session layer must follow the contracts below when introduced.

## 1. Product scope and non-goals

### Product scope

Artisan Mobile is a phone/tablet application that directly connects to a paired
roaster controller and monitors temperature channels.

The first end-to-end path is:

```text
Android app
  -> Bluetooth Classic SPP / RFCOMM
  -> Modbus RTU Function Code 03
  -> OLOMO device profile and driver
  -> Channel 1 / Channel 2 temperature samples
```

The current transport is Bluetooth Classic SPP. The current protocol is Modbus
RTU, using FC03 Read Holding Registers. OLOMO is the first supported device and
the built-in factory-default profile, not the identity of the whole application.

### Non-goals for v0.1

The following are deliberately outside this baseline:

- cloning Artisan Desktop;
- a cloud platform, account system, cloud synchronization, or database;
- `INTERNET` permission;
- PID or device control, including heat, fan, or speed writes;
- a second real-device driver;
- a complete Artisan profile or roast-data import/export implementation;
- roast charts, RoR, roast events, background curves, or a full event system;
- a general-purpose device-control framework;
- guessing undocumented OLOMO registers, mappings, or private Bluetooth UUIDs.

The v0.1 release gate is real-device validation of the OLOMO read-only path. It
does not turn assumptions into guarantees: unknown behavior remains explicitly
unknown until captured and verified on hardware.

## 2. Architecture and dependency rules

### Contractual layering

The required dependency direction is:

```mermaid
flowchart TD
    UI[UI / Presentation]
    Profile[Device / Profile]
    Driver[Driver / Repository]
    Protocol[Protocol Client]
    Transport[Transport]

    UI --> Profile
    Profile --> Driver
    Driver --> Protocol
    Protocol --> Transport
```

The layers have these responsibilities:

| Layer | Responsibility | Must not know |
| --- | --- | --- |
| UI / Presentation | Render state, accept user intent, expose device/profile/debug controls | Bluetooth socket details, Modbus framing, OLOMO registers |
| Device / Profile | Describe transport, discovery, protocol, channels, scale, units, and polling | Android views, socket I/O, raw protocol parsing |
| Driver / Repository | Apply a profile to a device and expose channel readings/samples | UI widgets, vendor assumptions outside the profile |
| Protocol | Encode/decode protocol frames, CRC, validation, timeout/error semantics | Channel meaning, device brand, BT/ET labels |
| Transport | Connect, disconnect, reconnect, discover where supported, and exchange raw bytes | OLOMO, Modbus registers, scale, temperature semantics |

The current repository maps to the contract as follows:

- `MainActivity` is the current native Android presentation coordinator.
- `DeviceProfile`, `DeviceProfileRegistry`, `ActiveProfileManager`,
  `DeviceProfileJsonCodec`, and `DeviceProfileHydrator` are the current
  profile/state boundary.
- `ModbusDeviceRepository` is the current profile-driven driver/repository.
- `ModbusRtuClient` and `ModbusRtuCodec` are the current protocol boundary.
- `BluetoothClassicSppTransport`, `BluetoothSppModbusExchange`, and the Android
  SPP socket factory are the current transport boundary.
- `RoastSession`, `RoastSessionViewModel`, the `RoastChart` presentation model,
  and the existing Compose component system now provide the ART-9 / ART-10
  session and live-chart foundation. RoR, event, and persistence consumers
  remain future layers owned by ART-11～ART-14.

### Architecture constraints and invariants

These rules are mandatory for new code and review:

1. UI code must not open, read, write, or close a Bluetooth socket directly.
2. Profile management UI must not import or call the Modbus parser.
3. Generic transport code must not contain OLOMO names, registers, channel scale,
   BT/ET meaning, or polling assumptions.
4. Generic protocol code must not contain OLOMO registers, temperature units, or
   device-specific channel semantics.
5. Adding a new Device Profile must not require editing
   `BluetoothClassicSppTransport` or the generic Modbus parser.
6. `activeProfile` is the source of truth for discovery, transport selection,
   driver construction, and channel metadata in the current session.
7. A single RFCOMM stream has at most one in-flight Modbus transaction.
8. Blocking I/O and polling do not run on the Android main thread.
9. Profile, protocol, and driver core behavior remains JVM-unit-testable without
   a phone, Bluetooth adapter, or real roaster.
10. Sample errors must preserve the sample timeline and must not silently become
    successful readings.
11. Stored roast data in future work must snapshot profile/channel metadata; it
    must not depend on the profile still being present later.
12. UI state must describe connection/error state with text or another semantic
    cue; color alone is never the only status signal.

## 3. Device Profile contract

A `DeviceProfile` is the declarative device contract consumed by the driver and
transport composition. In the current Kotlin model it contains:

```kotlin
DeviceProfile(
    id,
    displayName,
    transport,
    discovery,
    protocol,
    channels,
    pollingIntervalMs,
)
```

### Profile fields

| Field | Meaning | v0.1 rule |
| --- | --- | --- |
| `id` | Stable local identity used by the registry and persisted selection | Non-blank, unique, and not the reserved `olomo` ID |
| `displayName` | Human-readable profile name | Required and non-blank |
| `transport` | Transport kind and service identifier | Currently `BLUETOOTH_CLASSIC_SPP` plus canonical SPP UUID |
| `discovery` | Optional device-name matching rule | Profile-specific; `OLOMO_` is not a global Bluetooth filter |
| `protocol` | Protocol kind and response timeout | Currently `MODBUS_RTU`, timeout greater than zero |
| `channels` | Ordered channel definitions | At least one; each channel has a stable ID and Modbus address metadata |
| `scale` | Raw-register to presentation-value multiplier | Belongs to `ChannelProfile`, never generic Modbus code |
| `unit` | Presentation unit for a channel | Belongs to channel metadata; current OLOMO value is `°C` |
| `pollingIntervalMs` | Delay between polling cycles | Greater than zero; OLOMO baseline is `3000 ms` |

`slaveId`, `registerAddress`, and `quantity` are channel/driver metadata. The
generic Modbus client validates their protocol ranges but does not know what a
channel means.

### JSON schema and versioning

Local JSON uses the versioned envelope documented in [`PROFILE_SCHEMA.md`](PROFILE_SCHEMA.md).
The current schema version is `1`; the Kotlin `DeviceProfile` data class does not
duplicate the envelope's `schemaVersion` field.

The ART-6 parser validates, at minimum:

- schema version `1`;
- required identity, transport, discovery, protocol, channel, and polling fields;
- canonical service UUID and supported enum values;
- `slaveId` in `1..247`;
- register address in `0..65535`;
- quantity in `1..125`;
- positive response timeout and polling interval;
- finite channel scale;
- non-empty channels and unique channel IDs.

Future schema changes must follow this process:

1. Add a new schema version instead of changing the meaning of an existing field
   in place.
2. Keep parsing and migration in the profile boundary, not in UI, transport, or
   protocol code.
3. Make migration deterministic and unit-testable.
4. Preserve the original profile ID unless the migration explicitly requires a
   new identity.
5. Reject unknown or unsafe values with a user-visible, source-specific error;
   never silently reinterpret them as a different device.

### Built-in OLOMO factory default

`BuiltInDeviceProfiles.OLOMO` is the factory default with ID `olomo`. Its current
verified code baseline contains the OLOMO-specific SPP/discovery values, Modbus
timeout, two channels, scale `0.1`, and `3000 ms` polling interval. The complete
device-specific evidence and remaining hardware assumptions live in
[`devices/OLOMO.md`](devices/OLOMO.md).

The built-in profile is always available to the registry and cannot be replaced
by an external profile. OLOMO-specific values must remain in the OLOMO profile or
driver boundary; they must not migrate into generic transport/protocol code.

## 4. Active Profile lifecycle

The profile lifecycle is the following data flow:

```text
First launch
  -> registry contains built-in OLOMO
  -> no persisted ID
  -> activeProfile = OLOMO
  -> persist "olomo"

Startup with local profiles
  -> scan filesDir/device-profiles/*.json
  -> parse and validate each file
  -> register valid profiles
  -> keep source/error for invalid files
  -> restore persisted activeProfileId
  -> missing/invalid persisted ID => activeProfile = OLOMO
  -> persist "olomo" when fallback occurs

Import
  -> parse and validate local JSON
  -> reject reserved/duplicate ID
  -> register profile
  -> activate it immediately
  -> persist activeProfileId

Manual switch
  -> select an already registered profile by ID
  -> persist activeProfileId
  -> refresh profile-dependent discovery/session state
```

`DeviceProfileHydrator` owns startup directory hydration. `ActiveProfileManager`
owns restore, fallback, selection, and persistence. The Android preference store
is a local implementation of `ActiveProfileIdStore`; the lifecycle contract does
not require a database or cloud service.

Fallback is intentionally narrow: an unavailable, corrupt, or invalid persisted
profile must not make the app silently adopt an arbitrary external profile. The
factory default is OLOMO, and fallback writes `olomo` back to the local store so
the next launch has a valid baseline.

### Profile ID rules

Profile IDs are stable local identifiers, not display labels. They must be
case-sensitive in storage and treated consistently everywhere.

- `olomo` is reserved for the built-in profile.
- An external profile must not use `olomo`, even if it has different content.
- A duplicate external ID must produce a recognizable duplicate-profile error.
- Registration/import must be atomic from the user's perspective: a duplicate
  or invalid profile is not added and cannot change `activeProfileId`.
- Registry implementations must not silently replace an existing profile under
  the same ID.
- The duplicate error should include the source and ID so ART-7 can display an
  actionable message.

This is an explicit contract for the ART-6 review gap. The low-level registry
replacement behavior in an earlier ART-6 implementation must be guarded or
changed before a consumer treats it as a valid import path; ART-7 is the first
UI consumer and must not expose silent overwrite behavior.

## 5. Connection and polling lifecycle

The connection state machine is:

```text
paired device
  -> bind transport(profile, device)
  -> connect
  -> connecting
  -> connected
  -> start polling
  -> disconnect or transport error
  -> disconnected/error
  -> optional reconnect
```

### Ownership

- `BluetoothSppTransportRegistry` owns process-local transport reuse keyed by
  profile ID and device address. This prevents an Activity recreation from
  creating a second socket for the same profile/device key.
- `MainActivity` currently owns the listener binding and
  `ModbusPollingSession` lifecycle for the visible screen.
- A future session/ViewModel layer may take over presentation ownership, but it
  must retain the same transport reuse and single-polling-session invariant.
- Switching active profiles must stop the current polling session, detach the
  old listener, and bind subsequent discovery/connection work to the new
  profile. It must not reuse a transport created for a different profile ID.

### Lifecycle rules

1. Discovery receives the current `activeProfile`; it does not use a global
   `OLOMO_` filter.
2. A selected device is bound with the current profile before connecting.
3. A connected transport can start one polling session only.
4. Polling runs on a scheduler/background executor; UI updates are marshalled to
   the main thread.
5. Disconnect stops polling before transport teardown.
6. Reconnect reuses the profile/device transport key and starts polling only
   after the connected state is observed.
7. Activity recreation must not create a duplicate socket or duplicate polling
   session. The recreated presentation layer reattaches to the existing
   process-local transport state.
8. A profile switch/import invalidates the selected device/session binding and
   requires fresh discovery under the new profile.

Timeout and disconnect are transport/session failures, not reasons to change
the active profile. Only profile identity or profile validity failures use the
OLOMO fallback path.

## 6. Modbus transaction rules

The v0.1 protocol contract is Modbus RTU FC03 Read Holding Registers:

```text
Request:  slave | 03 | start address | quantity | CRC16
Response: slave | 03 | byte count | register bytes | CRC16
```

The generic protocol layer must:

- calculate CRC16 for each frame;
- validate slave ID, function code, byte count, exact frame length, and CRC;
- reject short or incomplete frames;
- parse Modbus exception responses and propagate the exception code;
- propagate timeout and I/O errors without converting them to valid values;
- serialize transactions on one RFCOMM stream.

`ModbusRtuClient` currently serializes transactions with a lock and records debug
telemetry. `ModbusDeviceRepository` applies the current profile's channels in
order, so the OLOMO two-channel path is a sequence of independent FC03 reads,
not a protocol-layer assumption about OLOMO.

### Required debug telemetry

The current debug model must remain available to the UI and future sessions:

- last TX HEX;
- last RX HEX;
- response latency;
- CRC result;
- last error;
- parsed raw register value;
- scaled value and unit at the channel boundary;
- active profile, device name, MAC/address, and connection state.

No debug panel may fabricate a successful response when parsing failed. A missing
RX frame, failed CRC, timeout, or exception response must remain distinguishable.

## 7. Channel semantics and mapping

The driver/profile boundary exposes stable `Channel 1`, `Channel 2`, and channel
IDs from the profile. With no saved mapping, the built-in OLOMO profile follows
the 2026-11-19 hardware conclusion: Slave 1 is BT and Slave 2 is ET. The older
vendor Artisan settings file's input numbers are the opposite and are not the app
default. Saved channel roles override the default. Other profiles must not infer
BT or ET from channel position.

BT/ET is a user-facing semantic mapping/presentation concern. The intended flow
is:

```text
Profile channel metadata
  -> raw/scaled channel readings
  -> verified OLOMO mapping or user mapping to semantic labels
  -> Roast Session / chart / event consumers
```

The mapping must not alter the Modbus request parser, transport, or raw channel
identity. A missing or unmapped semantic label is valid and should be displayed
as `通道 1` / `通道 2` until the user or a verified device rule maps it.

## 8. UI information architecture

The product UI is organized around five related surfaces:

1. **Monitor** — selected device, connection state, latest channel readings, and
   last update time.
2. **Device/Profile management** — active profile, available profiles, selection,
   validation state, and device discovery scoped by the active profile.
3. **Profile import** — local JSON file selection, validation feedback, duplicate
   ID feedback, and immediate activation after a successful import.
4. **Channel mapping** — user-facing mapping of generic channels to semantic
   labels such as BT/ET; it does not rewrite protocol/profile identity.
5. **Debug panel** — opt-in raw transport/protocol telemetry and last error.

The current ART-5 native Activity implements the Monitor and Debug foundations,
plus a placeholder Channel mapping action. Profile management/import is a later
UI task and is intentionally not implemented by ART-16.

Any future UI must preserve these information boundaries. The Profile UI may
call a profile-facing state/API, but it must not know Bluetooth socket classes,
Modbus frame bytes, or OLOMO register constants.

## 9. Error-handling policy

Errors are classified by the layer that can act on them:

| Error | Policy | User-visible behavior |
| --- | --- | --- |
| One channel timeout, CRC failure, malformed response, or Modbus exception | Record error on that channel/sample and continue the next channel/cycle when the transport remains usable | Show channel error and retain debug telemetry; do not display a fake value |
| Transport I/O failure or RFCOMM disconnect | Stop or suspend polling and move connection state to error/disconnected | Show connection state and reconnect action |
| Explicit user disconnect | Stop polling and disconnect | Show `Disconnected`; do not treat as an error |
| Unsupported transport/protocol profile | Do not construct the driver | Show profile-specific unsupported configuration error |
| Invalid/corrupt profile file | Reject that file; keep other valid profiles | Show source filename and validation reason |
| Duplicate external profile ID | Reject without overwrite or activation | Show duplicate ID and existing-profile conflict |
| External profile attempts to replace OLOMO | Reject without overwrite or activation | Explain that built-in OLOMO is reserved |
| Persisted active profile missing/invalid | Fall back to built-in OLOMO and persist `olomo` | Show that fallback occurred and preserve the failure reason when available |
| Unknown schema version or failed migration | Reject the profile; do not guess | Show supported/current schema version |

Profile failures should be isolated per file during directory hydration. A bad
file must not hide valid profiles or prevent the factory default from loading.

## 10. Extensibility rules

Adding a second controller follows this path:

1. Define a profile schema mapping its identity, transport, discovery, protocol,
   channels, scale, units, and polling behavior.
2. Reuse an existing generic transport/protocol implementation where possible.
3. Add a device-specific driver only when the profile-to-sample translation is
   not expressible by the existing driver contract.
4. Add JVM tests for schema, validation, protocol, and driver behavior before
   requiring hardware.
5. Add Android integration and real-device checks only at the boundary that
   actually depends on Android or hardware.

New transport or protocol kinds must be additive. They must not add an OLOMO
conditional to an existing generic class. Vendor-specific registers, scaling,
polling, capability flags, and semantic mappings stay in the profile/driver
area.

The future Roast Session consumes a normalized sample stream and a metadata
snapshot. It must not depend on Bluetooth, Modbus, an OLOMO class, or a live
registry entry. This keeps later charts, RoR, events, persistence, and history
portable across devices.

## 11. Testing strategy

### JVM unit tests

The following must be tested without a real phone or device:

- Profile JSON parsing, schema version, required fields, enum/UUID validation,
  ranges, scale, units, and duplicate channel IDs.
- Profile directory hydration, per-file failure isolation, reserved OLOMO ID,
  duplicate profile ID behavior, and active-profile persistence/fallback.
- Modbus CRC known vectors, FC03 request encoding, valid responses, wrong slave,
  wrong function, wrong byte count, short/incomplete frames, exact frame length,
  CRC failure, exception responses, timeout propagation, and UInt16 boundaries.
- Driver channel iteration, scaling, unit propagation, per-channel errors, and
  polling interval/session start-stop behavior.
- Future normalized sample, session, RoR, event, and persistence contracts.

Tests should use real byte arrays and deterministic clocks/exchanges where the
behavior is protocol or domain logic. Mocks must not replace the parser's actual
byte validation.

### Android UI and lifecycle tests

Android tests must exercise state and interaction, including:

- first-launch OLOMO display and fallback messaging;
- profile list and active-profile selection;
- import success, malformed file, missing field, duplicate ID, and reserved ID;
- connection state transitions and debug visibility;
- rotation/recreation without duplicate socket or polling session;
- permission denied/granted states;
- Light/Dark/System rendering and readable status/error text.

Static inspection or a passing JVM test is not proof that the loaded Android UI
behaves correctly. Relevant flows require emulator, screenshot, or real-device
evidence as appropriate.

### Real-device verification

Bluetooth lifecycle and actual OLOMO behavior are validated in the v0.1 release
gate. The test record must retain device identity, connection state, TX/RX HEX,
latency, CRC result, raw/scaled values, errors, duration, reconnect behavior,
and the confirmed or unresolved BT/ET mapping. Until then, SPP UUID, scale,
mapping, and long-duration polling assumptions remain provisional.

## 12. UI/UX design workflow and reference sources

Future UI tasks must establish visual direction before component implementation.
The required order is:

```text
Linear UI Issue
  -> read docs/design.md, docs/ui-design.md, and component catalog
  -> define visual direction, hierarchy, density, shape, and motion
  -> select only the relevant reference guidance
  -> implement with Artisan-owned components/tokens
  -> run UI/accessibility audit
  -> verify on emulator/device or screenshot
  -> obtain human visual approval
  -> code review and merge
```

The following sources have distinct roles. They are references, not production
dependencies:

### OJO Design Skills — process and anti-generic-UI guardrail

Source: [OJO Design Skills](https://github.com/touchine-ojo/OJO-Design-Skills)

Use OJO before a new or substantially changed UI to define visual direction,
hierarchy, density, shape, motion, and a design-review checklist. OJO is not an
Android UI framework and must not be added as an app dependency.

The agent must not generate a screen by freely combining repeated default
Card/List/Button templates. Existing Artisan components take precedence over a
new near-duplicate component.

### Material 3 Expressive — Android implementation foundation

Source: [Android Jetpack Compose Material 3](https://developer.android.com/develop/ui/compose/designsystems/material3)

Use Material 3/Expressive for Android component behavior, accessibility,
interaction, typography, shape, and motion foundations when the project adopts
Compose. It is an implementation foundation, not the final Artisan visual
identity. A Compose migration should first establish `ArtisanTheme` and
Artisan-owned component wrappers.

### Palladio Design Language & System — tokens and governance reference

Source: [Palladio Design Language & System](https://github.com/bext1998/palladio-design-language-system)

Use Palladio for the ideas of Primitive -> Semantic -> Component tokens,
Contract/Guardrail/Experiment separation, accessibility, reduced motion, and a
human visual approval gate. Palladio's dark, line, and surface hierarchy may be
considered as a visual candidate, but it is not Artisan's settled style.

Do not add Palladio CSS/TypeScript packages and do not copy its token values as
final Android values without actual screen validation.

### UI Skills — audit and polish reference

Source: [UI Skills](https://www.ui-skills.com/)

Use this as a supplementary source for UI audit, accessibility, consistency,
polish, semantic-token, and design-system review. Web-only Tailwind, shadcn,
CSS, or ARIA implementation details must not be copied directly into Android.

### Project UI catalog

The project should build a small, checked-in catalog so later tasks reuse the
same components and states:

```text
docs/ui/
├─ ui-design.md
├─ components.md
└─ screenshots/
   ├─ monitor.png
   ├─ metric.png
   ├─ status.png
   ├─ profile-row.png
   └─ debug-panel.png
```

Each catalog entry records purpose, allowed variants/states, forbidden uses,
reference screenshot, accessibility requirements, and touch-target requirements.
When a matching component exists, a later task must reuse it or explain why a
new component is necessary.

Superdesign is optional for visual exploration/prototyping only. Compose
Unstyled is optional only after Artisan has a mature component language. Neither
is a v0.1 production foundation.

## 13. Theme and Light/Dark mode contract

Theme support is part of the UI foundation and must not be postponed until every
screen is complete. The three persisted user-facing modes are:

| Mode | Behavior |
| --- | --- |
| `SYSTEM` | Default; follows the Android system Light/Dark setting |
| `LIGHT` | Explicitly uses the light theme |
| `DARK` | Explicitly uses the dark theme |

### Theme behavior

- First launch defaults to `SYSTEM`.
- In `SYSTEM`, a system theme change updates the app automatically.
- Settings must expose all three choices using human-readable labels.
- `LIGHT` and `DARK` override the system choice until the user selects `SYSTEM`.
- The selection is persisted locally and survives app restart.
- Switching back to `SYSTEM` immediately resumes system-following behavior.
- Theme changes must not recreate a Bluetooth socket, create a second polling
  session, or change `activeProfile`.

### Semantic tokens and accessibility

Light and Dark each require semantic, Android-friendly tokens for at least:

```text
background / surface / raised surface / primary text / secondary text
border / accent / success / warning / danger / info
```

Feature UI must consume semantic tokens rather than scatter hard-coded colors.
Light and Dark contrast must be validated independently; Dark is not merely an
inverted Light palette. Connected, timeout, and error states need text, icon, or
shape support in addition to color. Temperature and debug-heavy content must
remain readable in both modes. Reduced-motion preferences must be respected by
future transitions.

ART-16 records this contract only. It does not implement Compose migration,
theme switching UI, or the final token set. Those belong to the UI foundation
work blocked by this baseline.

## 14. Code review checklist

A future PR is architecturally acceptable only when reviewers can answer yes to
the relevant items below:

- Does the change stay within its Linear Issue scope?
- Is the dependency direction preserved?
- Does the UI avoid socket/Modbus/OLOMO-register knowledge?
- Does a new profile avoid changes to generic transport/protocol code?
- Are profile IDs validated without silent overwrite?
- Is active-profile persistence/fallback deterministic?
- Are blocking operations off the main thread?
- Are protocol/profile/driver behaviors covered by JVM tests where possible?
- Are UI states and errors accessible and distinguishable without color alone?
- Does theme switching leave transport, polling, and active profile untouched?
- Are real-device claims separated from unit/emulator evidence?
- Are new visual decisions recorded before implementation and approved by a
  human after screenshot/device review?

## 15. Scope boundary for ART-16

This issue establishes this document as the v0.1 design baseline. It does not
implement:

- Profile management UI;
- Profile import UI;
- Channel mapping UI;
- a new transport or protocol;
- a second real-device driver;
- Compose migration, `ArtisanTheme`, theme switch controls, or production
  design-token resources.

Those changes require their own Linear Issues and must use this document as the
architecture and review contract.
