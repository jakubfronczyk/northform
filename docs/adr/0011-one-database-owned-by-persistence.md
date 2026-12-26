---
status: proposed
date: 2026-12-26
---

# One database, owned by `:persistence`

Every feature stores into the one SQLite database: one `NorthformDb`, one append-only chain of
`.sqm` migrations with a `databases/N.db` snapshot per version, one `.sq` file per concern. The
store ports belong to the domain modules (ADR 0010); their SQL implementations, the tables and the
migrations live in `:persistence`. A schema change is a pull request of its own, and only one is open
at a time, because two would claim the same migration number and the snapshot is a binary that cannot
be merged.

The migration chain is replayed against the snapshots by `verifySqlDelightMigration` in the JVM
tests, so a broken migration fails before a device sees it.

## Considered options

- **A database per feature:** removes the shared migration chain, but history across run and gym,
  future cross-feature queries and the single backup file would each have to be rebuilt on top of
  several files.
- **Each feature module owns its tables through SQLDelight's schema dependencies:** a module can
  include another module's schema, but they share one database name, so it still ends as one chain
  with more moving parts.
- **Room for KMP:** would not remove the migration collisions and would replace the SQL-first schema
  (binary stream chunks, hand-written migrations) that ADR 0007 chose.

The cost is a serial schema queue: schema work in two features waits for each other.

Revisit if: schema pull requests collide often enough to slow feature work, or a feature needs a
different storage engine.
