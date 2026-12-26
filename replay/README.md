# :replay

The fixture codec, the in-memory replay store and the bundled fixtures. A replay run uses the same session as a real
one, so the simulator and the tests can drive the app without a sensor.

- **Owns:** the fixture format (frozen), the replay sensor and location, the recording tap.
- **May import:** `:core`, `:engine` (main); `:testSupport`, `:persistence` (tests).
- **Never:** UI, platform APIs.
