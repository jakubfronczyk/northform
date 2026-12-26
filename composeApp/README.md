# :composeApp

The Compose Multiplatform UI. It shows models and calls actions; it decides nothing about a recording.

- **Owns:** `ui/` (screens, `AppRoot`), `ui/run/`, `ui/sensor/`, `ui/crash/`, `ui/theme/` (every colour, text style
  and recurring size lives here only).
- **May import:** `:core`, `:engine`.
- **New code goes here if** it is a screen. A feature's screens live in their own package under `ui/`, and a feature's
  package never imports another feature's package.
- **Never:** `:adapters`, `:persistence`, a literal colour or size outside `ui/theme/` (`just check-style`).
