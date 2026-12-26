# :testSupport

Shared test helpers and port contracts: the reducer harness, hand-written runs, and the abstract contract tests that
the fake and the real implementation of a port must both pass (`RecordingStoreContract`, `ProfileStoreContract`, ...).

- **Owns:** `testing/`.
- **May import:** `:core`, `:engine`. Only other modules' tests depend on it, never their main code.
- **New contract?** Add it here, run it against the in-memory fake and the SQL store.
