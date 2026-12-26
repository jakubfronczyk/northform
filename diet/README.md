# :diet

The diet feature's domain: foods, meals and the daily calories and macros, plus the store port it owns.
Pure Kotlin (`commonMain` only): no platform API, no I/O, no clock or dispatcher baked in. Empty skeleton: the
domain arrives with its own spec.

- **Will own (nothing yet):** the `diet/` model and rules, the `DietStore` port (an interface, never `expect/actual`,
  ADR 0002), and an in-memory fake for tests and previews.
- **May import:** `:core` only. Never another feature, never an adapter module.
- **Adapters implement its ports:** `:persistence` will hold `SqlDietStore` and `Diet.sq`; screens live in
  `:composeApp` under their own `ui/diet/` package.
- **Never:** Compose, SQLDelight, platform APIs, a store with an in-memory default in production wiring.

Allowed edges are in `tools/module-edges.txt` and checked by `just check`.
