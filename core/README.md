# :core

The shared kernel: the model every module speaks, the ports, the pure metrics and the GATT parsers. Pure Kotlin
(`commonMain` only): no platform API, no I/O, no clock or dispatcher baked in.

- **Owns:** `core/` model (Recording, Profile, ...), `core/ports/` (interfaces such as `RecordingStore`, `SavedRecordings`,
  `HeartRateSensor`, `LocationProvider`), `core/metrics/`, `core/gatt/`, `core/reliability/`.
- **May import:** nothing from this repo.
- **New code goes here only if** two features already use it. Until then it lives in the feature that needs it.
- **Never:** Compose, SQLDelight, platform APIs, another feature's types.

Allowed edges are in `tools/module-edges.txt` and checked by `just check`.
