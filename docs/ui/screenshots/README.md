# UI Screenshot Catalog

This directory stores real rendered Compose screenshots used by the component
catalog. Filenames should identify the surface and mode, for example:

```text
warm-workshop-light.png
warm-workshop-dark.png
```

Each screenshot record must include:

- app commit or version;
- emulator/device model and Android version;
- theme mode and language mode;
- screen density/size;
- capture date;
- the catalog components visible in the image.

## Captured evidence

Both captures below are real Compose runtime renders from the debug APK built
from commit `19ba25ac5dfbaf8539e3c684438e3d7a5e0035ed` and installed on a
physical test phone on 2026-09-14.

| File | Device / Android | Display | Theme / language | Visible components |
| --- | --- | --- | --- | --- |
| `warm-workshop-light.png` | Physical phone / Android 16 | 1440x3120, 600 dpi | Light / 繁體中文 | ArtisanSection, ArtisanStatus, ArtisanAction, ArtisanMetric, ArtisanDeviceRow, ArtisanProfileRow, ArtisanDebugValue |
| `warm-workshop-dark.png` | Physical phone / Android 16 | 1440x3120, 600 dpi | Dark / 繁體中文 | ArtisanSection, ArtisanStatus, ArtisanAction, ArtisanMetric, ArtisanDeviceRow, ArtisanProfileRow, ArtisanDebugValue |

## Removed captures

Earlier Monitor (ART-19) and Device Profile (ART-7) captures were taken on a
personal phone and showed third-party status-bar notification icons, so they
are not included in this public snapshot. Retake them on an emulator (or with
the status bar hidden) before adding them back.

The concept board generated for visual direction selection is intentionally not
copied here as screenshot evidence; it is not a runtime render.
