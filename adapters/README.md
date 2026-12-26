# :adapters

Platform adapters (iOS): CoreBluetooth, location, alerts, the Live Activity bridge, the clock. They implement ports
from `:core` and `:engine`.

- **Owns:** `adapters/ble/`, `adapters/location/`, `adapters/alerts/`, `adapters/liveactivity/`, `adapters/clock/`.
- **May import:** `:core`, `:engine`.
- **New code goes here if** it calls a platform API to fulfil a port. The Swift side stays "dumb hands"
  (`just check-seam`).
- **Never:** UI, storage, decisions about a run.
