# Artisan Compose Component Catalog

This catalog is the reuse contract for future UI Issues. A component with the
same role must be reused before a new near-duplicate is introduced.

All components live under `uk.dystopiaowo.artisanmobile.ui.components` and use
`ArtisanTheme` semantic tokens. User-visible labels are caller-provided so the
same component can render the default Traditional Chinese copy or an English
localization.

## Shared rules

- Minimum interactive target: 48dp.
- Light and Dark states must be captured and reviewed for every interactive
  component.
- Text, shape, or icon must supplement status color.
- Components do not access Bluetooth, Modbus, OLOMO registers, or Profile
  parser APIs.
- Components do not own feature navigation or persistence.
- Avoid stacking components into an undifferentiated grid of cards.
- Main-flow UI shows decisions, current state, data, and actions. It does not
  explain the app architecture, persistence implementation, protocol boundary,
  or review rationale.
- New components must not add a free-form explanatory paragraph to a section.
  Use a visible state, error, empty-state action, or a documentation change
  when the information is necessary.

## Components

### `ArtisanSurface`

- Purpose: warm, bounded working surface for a coherent group of content.
- Props: `modifier`, `raised`, content slot.
- Variants/states: base surface and raised surface; Light/Dark.
- Forbidden: wrapping every individual label in a separate surface; using it as
  a substitute for information hierarchy.
- Accessibility: content remains exposed to the semantic tree; do not hide
  important state inside decorative surfaces.
- Reuse: Monitor sections, profile detail, device detail, debug groups.
- References: `screenshots/warm-workshop-light.png`,
  `screenshots/warm-workshop-dark.png`.

### `ArtisanSection`

- Purpose: title hierarchy around one feature group.
- Props: `title`, content slot, `modifier`.
- Variants/states: title-only.
- Forbidden: using a section title as a replacement for a screen title or
  nesting more than one unrelated workflow under one section. Do not use a
  section title to introduce implementation notes or instructional prose.
- Accessibility: heading hierarchy must remain meaningful in the host screen.
- Reuse: Monitor, Device/Profile management, Debug, Settings.
- References: `screenshots/warm-workshop-light.png` and Dark counterpart.

### `ArtisanMetric`

- Purpose: display one high-priority numeric/temperature reading.
- Props: `label`, `value`, optional `unit`, optional `detail` / `trend`,
  `modifier`.
- Variants/states: normal, unavailable, error-detail supplied by caller;
  Light/Dark.
- Forbidden: encoding BT/ET meaning in the component; using color as the only
  unit/error indicator; truncating a value that must be read precisely.
- Accessibility: label, value, and unit must be announced as one understandable
  metric; tabular numerals improve scanning but do not replace the label.
- Reuse: channel metrics, future roast metrics, profile-independent samples.
- References: `screenshots/warm-workshop-light.png` and Dark counterpart.

### `ArtisanStatus`

- Purpose: pair a readable status label with a semantic status cue.
- Props: `label`, `kind`, optional `detail`, `modifier`.
- Variants/states: connected, disconnected, warning, error, info; Light/Dark.
- Forbidden: using an unlabeled colored dot or silently mapping a transport
  error to success.
- Accessibility: the label/detail is the source of meaning; the dot is
  supplementary.
- Reuse: connection, profile validity, permission, polling/session status.
- References: `screenshots/warm-workshop-light.png` and Dark counterpart.

### `ArtisanAction`

- Purpose: provide a consistent primary/secondary action wrapper.
- Props: `label`, `onClick`, `emphasis`, `enabled`, `modifier`.
- Variants/states: primary, secondary, enabled, disabled, pressed/focused;
  Light/Dark.
- Forbidden: using primary emphasis for every action or hiding destructive
  meaning in color alone.
- Accessibility: uses a platform button semantics and a minimum 48dp height.
- Reuse: connect/import/select/save/settings actions.
- References: `screenshots/warm-workshop-light.png` and Dark counterpart.

### `ArtisanDeviceRow`

- Purpose: show one paired device's identity, address, status, and optional
  connection actions.
- Props: `name`, `address`, `status`, optional connect/disconnect/reconnect
  callbacks and caller-provided `connectLabel` / `disconnectLabel` /
  `reconnectLabel`.
- Variants/states: idle, connected, unavailable, action-disabled; Light/Dark.
- Forbidden: embedding profile matching, Bluetooth permission checks, or socket
  operations inside the component.
- Accessibility: name/address/status are readable as one row; actions remain
  individually targetable.
- Reuse: profile-scoped paired-device lists.
- References: `screenshots/warm-workshop-light.png` and Dark counterpart.

### `ArtisanProfileRow`

- Purpose: show profile display name, stable ID, and active/selectable state.
- Props: `displayName`, `id`, `active`, optional `onSelect`,
  caller-provided `activeLabel` / `selectableLabel`, and `modifier`.
- Variants/states: active, selectable, unavailable/error supplied by caller;
  Light/Dark.
- Forbidden: reading registry/store state directly or exposing raw JSON parser
  errors without a caller-provided localized message.
- Accessibility: active state is written text; selectable rows expose button
  semantics and a 48dp interaction target.
- Reuse: Device/Profile management and later profile settings.
- References: `screenshots/warm-workshop-light.png` and Dark counterpart.

### `ArtisanDebugValue`

- Purpose: align a human-readable debug label with a raw/technical value.
- Props: `label`, `value`, `modifier`.
- Variants/states: populated, empty marker, error text; Light/Dark.
- Forbidden: dropping TX/RX/error distinctions or using debug values as primary
  monitor metrics.
- Accessibility: labels remain visible and values use a readable monospaced
  style; long values must remain selectable or otherwise inspectable.
- Reuse: TX/RX HEX, response latency, CRC, raw register, last error.
- References: `screenshots/warm-workshop-light.png` and Dark counterpart.

## Screenshot evidence

The screenshot catalog is stored under `docs/ui/screenshots/`. The required
evidence is a real render of the Compose demo in both Light and Dark modes, not
an AI concept image or a static code preview. Capture commands/device details
must be recorded in [`screenshots/README.md`](screenshots/README.md).
