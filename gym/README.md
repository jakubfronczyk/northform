# :gym

The gym feature's domain: exercises, sets, plans and the best set per exercise, plus the store port it owns.
Pure Kotlin (`commonMain` only): no platform API, no I/O, no clock or dispatcher baked in. Empty skeleton: the
domain arrives with its own spec.

- **Will own (nothing yet):** the `gym/` model and rules, the `GymStore` port (an interface, never `expect/actual`,
  ADR 0002), and an in-memory fake for tests and previews.
- **May import:** `:core` only. Never another feature, never an adapter module.
- **Adapters implement its ports:** `:persistence` will hold `SqlGymStore` and `Gym.sq`; screens live in
  `:composeApp` under their own `ui/gym/` package.
- **Intended to share with run (not used yet):** the `HeartRateSensor` port and the GATT heart-rate parser from `:core`.
  Sensor pairing stays run-owned.
- **Never:** Compose, SQLDelight, platform APIs, a store with an in-memory default in production wiring.

Allowed edges are in `tools/module-edges.txt` and checked by `just check`.
