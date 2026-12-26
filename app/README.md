# :app

The composition root and the iOS framework. It wires real, replay and fake implementations into `AppDeps`, owns
`AppModel`, and is the only module that sees everything.

- **Owns:** `AppDeps`, `AppModel`, `NorthformApp`, the boot order, the simulator/replay wiring.
- **May import:** every module (see `tools/module-edges.txt`).
- **New code goes here if** it only connects things. Rules belong in a domain module, screens in `:composeApp`.
- **Swift seam:** only the allow-listed symbols in `tools/check-seam.sh` may cross to Swift. A new module is
  `implementation`, not `export`, unless Swift needs one of its types.
