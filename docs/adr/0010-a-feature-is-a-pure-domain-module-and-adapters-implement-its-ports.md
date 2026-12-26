---
status: proposed
date: 2026-12-26
---

# A feature is a pure domain module; adapters implement its ports

The app is growing from running and walking to gym and diet. Each feature keeps its rules and the
ports it needs (its store, its inputs) in a Kotlin module that depends on `:core` only and holds no
platform code. Adapter modules (`:persistence`, `:adapters`) implement those ports and may depend on
the domain module they implement for; `:composeApp` holds a feature's screens in a package of its own;
`:app` wires everything. No feature depends on another feature. Anything two features share goes in
`:core`, and only once two features already use it.

Run was built first, before this ADR: its domain is `:run` (so `:adapters`, `:replay` and `:composeApp` depend on it today),
its screens stay in `:composeApp`, and its frozen contracts (ports, fixture format, reducer inputs, effects and
phases) are untouched. Gym is the first feature built to the shape, diet follows it, and run moves to it only when a
change needs it.

The module graph is the guard: Gradle rejects an import the build file does not declare, and
`tools/module-edges.txt` (checked by `just check`) rejects a new edge unless the list changes in the
same pull request.

## Considered options

- **Layers by role only (the shape before this ADR):** `:core`, `:run`, `:persistence`,
  `:composeApp`. Simple, but every new feature edits the same four modules, so parallel work collides
  in the same files.
- **One module, a package per feature, rules enforced by an architecture test:** no extra Gradle
  configuration and easy to promote to modules later. A test can be edited or skipped; a missing
  dependency in a build file cannot be argued with.
- **Vertical slices where each feature owns its UI, logic and data:** the usual answer for independent
  teams, but it splits the one database (ADR 0011) and loses queries across features.

The cost is more modules: each KMP module configures three targets, and each needs a README and an
entry in the edge list.

Revisit if: build configuration time per module becomes noticeable, or two features keep needing the
same type that is not in `:core`.
