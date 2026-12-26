# :engine

The run feature's domain: the pure reducer behind a channel mailbox, the sensor link, the store helpers.
Pure Kotlin; the platform is injected at the edges.

- **Owns:** `engine/run/` (reducer, session, phases), `engine/sensor/`, `engine/saved/`, `engine/store/`
  (including `InMemoryProfileStore`), `engine/profile/`, `engine/backup/`.
- **May import:** `:core`.
- **New code goes here if** it is run/walk logic. Gym and diet get their own domain modules, not folders in here.
- **Frozen:** the ports, the fixture format and the reducer's `State`/`Input`/`Effect` change only with a superseding ADR.
- **Never:** Compose, SQLDelight, platform APIs.
