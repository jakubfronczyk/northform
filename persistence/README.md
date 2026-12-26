# :persistence

The one database. SQLDelight, one `NorthformDb`, one append-only migration chain. It implements the store ports that
the domain modules own.

- **Owns:** every `.sq` file (one per concern), `migrations/N.sqm`, the `databases/N.db` snapshots, the `Sql*Store`
  classes, the native/JVM drivers.
- **May import:** `:core`, and a domain module only to implement the port it owns.
- **New schema:** one new `.sqm` (the next number) plus its snapshot, in a PR of its own. Only one schema PR is open
  at a time, because two would claim the same number.
- **Never:** UI, business rules, a second database.
