# Reusable modules and versioning

## Ownership

| Module | Owns | Must not own |
| --- | --- | --- |
| `artisan-core` | Roast profile metadata, `RoastSample`, `RoastSession`, snapshots, RoR, roast events, session serialization and persistence contracts | Android, Compose, chart libraries, Bluetooth, Modbus, vendor profiles |
| `artisan-android` | Generic `DeviceProfile` API and registry, generic transport/protocol contracts, Bluetooth Classic SPP and Modbus RTU adapters | App UI and vendor/factory profiles such as OLOMO |
| `app` | Compose screens, App lifecycle, OLOMO factory profile, and wiring concrete local persistence to core contracts | Public reusable domain contracts |

The existing API packages are kept stable for this extraction: `uk.dystopiaowo.artisanmobile.roast`, `.profile`, `.transport`, `.protocol`, and `.domain`. The downstream app imports the public roast domain API from `artisan-core`; it does not import Artisan UI or OLOMO implementation.

## Public API surface

`artisan-core` exposes the domain values and contracts the downstream app needs: `RoastSession`, `RoastSample`, `RoastChannelReading`, `RoastSessionSnapshot`, `RoastEvent`, `RoastEventStore`, `RoastSessionRepository`, `RoastJournalRepository`, and versioned session serialization types. Persistence implementations remain replaceable behind those contracts.

`artisan-android` exposes reusable `DeviceProfile` / registry contracts, Bluetooth device and SPP transport APIs, and the generic Modbus RTU client. The OLOMO profile definition remains in `app`; consumers can construct a `DeviceProfile` without depending on an OLOMO default.

## Version and compatibility policy

Modules publish the same `uk.dystopiaowo.artisan` group. This repository starts at `0.1.0`:

- Within `0.y`, additive, source-compatible API changes increment `z`.
- Removing/renaming a public type or member, changing its meaning or invariants, or changing persisted wire compatibility increments `y` and requires a downstream-app migration note.
- After `1.0.0`, normal SemVer major/minor/patch rules apply.

Every public API change must be visible in the module source diff and in this API inventory. The Artisan App build/tests catch internal call-site breaks; the downstream app composite build and integration test are the consumer compatibility gate. A breaking change is not accepted until both repos pin and build the new version, and the downstream app migration is documented. Do not treat a green Artisan-only build as consumer compatibility evidence.

## Dependency and pin strategy

The downstream app uses a Gradle composite build backed by an Artisan Mobile Git submodule at `external/artisan-mobile`. The downstream app Git tree records the submodule commit, so it pins an immutable source SHA without copying reusable code. Its dependency declaration names `uk.dystopiaowo.artisan:artisan-core:0.1.0`; Gradle composite substitution resolves that coordinate from the pinned checkout. Keep the declared module version and gitlink SHA together in every upgrade.

Normal downstream app setup:

```powershell
git submodule update --init external/artisan-mobile
./gradlew.bat :app:assembleDebug
```

For simultaneous Artisan module development, point the composite at another checkout without changing the committed pin:

```powershell
./gradlew.bat -PartisanMobileBuild=<path-to-artisan-mobile-checkout> :app:assembleDebug
```

Use the pinned submodule checkout for CI and reproducible builds. Maven publication is a future release channel; until a tagged release is published, the composite build is the supported dependency route. Never replace it with copied source or a moving branch dependency.

## Upgrade procedure

1. Select a reviewed Artisan commit or release tag and update the submodule gitlink to that exact SHA.
2. Update the dependency coordinate if the module version changed; record the old and new commit/version pair in the downstream app's integration documentation.
3. Review public API and persistence schema changes in the Artisan module diff; handle every breaking migration in the downstream app's roast adapter.
4. Run Artisan core/Android module tests, the independent Artisan App unit tests/build/lint, and the downstream app's roast tests and app build/lint against the selected pin.
5. Merge the Artisan module PR first, then the downstream app PR that pins its merged commit. Keep the two commits/PRs independently reviewable.

`artisan-android` is available for future device integration, but this dependency does not freeze OLOMO protocol behavior. ART-8 remains the hardware/protocol gate; ART-30 owns production OLOMO source integration.
