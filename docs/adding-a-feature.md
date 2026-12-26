# Adding a feature

The checklist for a new feature module (ADR 0010, 0011). Copy the shape of `:gym`; every step below is guarded by
`just check` or by the build.

1. **Module:** `<feature>/build.gradle.kts` copied from `gym/build.gradle.kts` (jvm, iosArm64, iosSimulatorArm64;
   depends on `:core` only), and `":<feature>"` in `settings.gradle.kts`.
2. **Allowed edges:** a line for the new module in `tools/module-edges.txt`, plus the edges that others need to it
   (`persistence`, `composeApp`, `app`, and `testSupport` for the contract test). Any edge not listed there fails
   `just check`.
3. **README:** `<feature>/README.md`: owns, may import, where new code goes. `just check` fails without it.
4. **Domain and port:** rules and the store port in `<feature>/src/commonMain`: pure Kotlin, a plain `interface`
   (ADR 0002), and its in-memory fake next to it. The contract test goes in `:testSupport` and runs against the
   fake and the SQL store.
5. **Storage:** `<Feature>.sq`, the next `.sqm` number and its `databases/N.db` snapshot, and `Sql<Feature>Store` in
   `:persistence`. One schema pull request open at a time. In wiring the store is required, never defaulted to an
   in-memory fake.
6. **Screens:** a package `ui/<feature>/` in `:composeApp`; it never imports another feature's package. `AppRoot`
   gets one input group for the feature (`AppRootInputs.kt`), not loose parameters.
7. **Wiring:** `:app` adds the feature's dependencies next to the existing ones. `implementation(project(...))`,
   never `export`, unless Swift needs one of its types (`just check-seam`).
8. **Words:** a new term goes into `GLOSSARY.md` the first time it is used.
9. **Gate:** `just check`, `just test-all`, `just link`.
