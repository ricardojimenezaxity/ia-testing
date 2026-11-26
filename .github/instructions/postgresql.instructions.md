---
applyTo: "**/db/**,**/database/**,**/liquibase/**,**/*changelog*.xml,**/persistence/**,**/*.sql"
---
# PostgreSQL Engineering Standards

## Purpose and scope
Define reusable relational design, integrity, security and performance rules for PostgreSQL. Use the project's approved PostgreSQL version; validate version-specific features. These rules complement `liquibase.instructions.md`, which governs structural changes, and do not authorize standalone DDL or data migrations. Project-specific conventions and approved ADRs govern choices not fixed here. Escalate conflicts rather than silently overriding rules.

## PG-001 — Relational design
- Model business invariants and ownership before physical tables. Prefer normalized relational structures; justify denormalization with measured needs.
- Avoid generic entity-attribute-value models or JSON for data requiring relational integrity unless justified.
- Document cardinality, lifecycle, optionality and ownership. Do not derive aggregates solely from API endpoints.

## PG-002 — Naming
- Prefer English, lowercase snake_case, unquoted identifiers and consistent singular/plural convention per project.
- Avoid reserved words and ambiguous abbreviations; keep identifiers within PostgreSQL's default 63-byte limit.
- Use consistent constraint/index names, e.g. `pk_<table>`, `fk_<table>_<reference>`, `uq_<table>_<columns>`, `ck_<table>_<rule>`, `ix_<table>_<columns>`. Shorten deterministically when necessary; avoid collisions.
- Preserve existing approved conventions rather than renaming objects gratuitously.

## PG-003 — Schema ownership
- Assign each domain an explicit owner and schema/database boundary according to approved architecture.
- Do not create cross-service foreign keys or direct cross-service table dependencies without explicit architectural approval.
- Qualify schema-sensitive references; control search_path and avoid writable untrusted schemas in privileged contexts.
- Coordinate schema bootstrap and Liquibase metadata placement with infrastructure owners.

## PG-004 — Tables and integrity
- Define a primary key for each persistent entity table; justify exceptions such as specialized staging structures.
- Use NOT NULL for mandatory attributes, explicit defaults only when semantically correct, and database constraints for enforceable invariants.
- Do not use empty strings, zero or arbitrary sentinel dates to represent missing values.
- Define lifecycle and retention requirements; do not assume soft deletion or cascading deletion is always appropriate.

## PG-005 — Data types
- Select types by domain semantics, range and precision: integer/bigint for integral values, numeric(p,s) for exact decimals, boolean for binary flags, uuid for UUID identifiers, text or varchar(n) according to real length constraints.
- Avoid floating point for exact monetary calculations. Use date for calendar dates and timestamptz for instants.
- Use jsonb for justified flexible structures; document expected shape and indexing needs. Do not use it to bypass relational constraints.
- Evaluate enum types versus reference tables or CHECK constraints based on evolution requirements. Do not assume an API enum requires a PostgreSQL enum.

## PG-006 — Primary keys
- Choose UUID, bigint identity or a justified natural/composite key according to domain and distribution needs; document the choice.
- Prefer GENERATED AS IDENTITY for new numeric generated keys when appropriate. Do not assume sequential identifiers are gapless.
- Keep identifiers stable and avoid embedding mutable business meaning. Enforce business uniqueness separately where required.

## PG-007 — Foreign keys
- Use foreign keys within the owning domain where referential integrity is required. Match referenced types and uniqueness.
- Specify deletion/update behavior deliberately. Prefer restrictive behavior unless cascade or set null reflects an approved lifecycle.
- Evaluate indexes on referencing columns based on joins and parent updates/deletes; PostgreSQL does not automatically create these indexes.

## PG-008 — Constraints
- Enforce business uniqueness with UNIQUE constraints or justified unique indexes. Consider NULL semantics explicitly (including NULLS NOT DISTINCT when appropriate).
- Use CHECK for row-local invariants; do not rely on CHECK for cross-row or cross-table rules.
- Validate existing data before tightening constraints. Do not silently discard or rewrite invalid records.

## PG-009 — Indexes
- Derive indexes from actual or expected query patterns, joins, sorting and uniqueness requirements. Avoid indexing every column.
- Account for indexes already created by primary key and unique constraints. Avoid redundant indexes and justify composite column order.
- Prefer B-tree for ordinary equality/range workloads; justify GIN, GiST, BRIN, partial or expression indexes based on access patterns.
- Consider write overhead, storage, selectivity and maintenance. For large active tables assess concurrent index creation and its Liquibase transaction/recovery implications; do not apply it blindly.

## PG-010 — Audit fields
- Define creation/modification timestamps and actor identifiers where required. Choose a consistent application or database ownership strategy.
- Do not assume a DEFAULT automatically updates a modification timestamp. Use approved application logic or an explicitly governed trigger.
- Do not confuse audit timestamps with a complete audit trail. Protect actor identifiers and sensitive audit data.

## PG-011 — Time handling
- Store instants using timestamptz and exchange timestamps with explicit offsets (prefer UTC for interchange). PostgreSQL does not preserve the original time-zone name in timestamptz.
- Use timestamp without time zone only for intentional local wall-clock values; store zone identifiers separately when needed.
- Distinguish transaction time, event time and processing time. Test relevant time-zone boundaries.

## PG-012 — Security and permissions
- Apply least privilege. Prefer distinct migration/owner and runtime roles; runtime applications should not have schema-changing privileges.
- Avoid superuser access, public grants and credentials in changelogs or source. Use parameterized queries and approved secret management.
- Assess sensitive data classification, encryption, masking, retention and tenant/project isolation. Row-level security is an explicit design decision, not an automatic substitute for authorization.
- Restrict SECURITY DEFINER functions and fix their search_path when justified. Govern structural grants through the approved migration lifecycle; coordinate role provisioning separately.

## PG-013 — Query performance
- Select only required columns, use bounded pagination and deterministic ordering; consider keyset pagination for large datasets.
- Avoid N+1 access, unnecessary casts on indexed columns and unbounded queries. Measure rather than assume index effectiveness.
- Review EXPLAIN plans with representative data; EXPLAIN ANALYZE executes the statement, so use only safe authorized workloads in appropriate environments.
- Consider statistics, autovacuum, connection limits and workload before recommending tuning. Do not change server settings without approval.

## PG-014 — Transactions and concurrency
- Keep transactions short and define atomic business boundaries. Avoid external network calls while holding database locks where feasible.
- Select isolation and locking based on invariants; account for concurrent updates, deadlocks and serialization failures. Retry only safe, bounded operations.
- Evaluate DDL locks, table rewrites, backfills, disk usage and compatibility before migration. Use staged expand-and-contract when necessary.
- Coordinate event publication and database consistency with approved architecture; do not assume Kafka and PostgreSQL share an atomic transaction.

## PG-015 — Application/JPA compatibility
- Align SQL types, nullability, identifier generation, precision, enum representation and temporal semantics with approved application mappings.
- Coordinate changes with application owners; do not edit their code from a database task.
- Liquibase owns schema evolution. Hibernate automatic create/update/drop is prohibited for managed schemas; validation may be used under approved configuration.

## PG-016 — Validation and evidence
- Validate on the target PostgreSQL major version using a temporary authorized database, not an unrelated in-memory substitute.
- Check fresh installation and upgrade paths where applicable, constraints with positive/negative cases, expected indexes, permissions and repeat execution behavior.
- Assess query plans with representative volume when performance is a criterion. Report limitations when data or tooling is unavailable.
- Record actual commands, target version, results and sanitized evidence. Never report PASS for unexecuted checks.

## PG-017 — Liquibase governance
- All structural changes must follow the existing Liquibase XML policy, including native change types, new changesets, immutable executed history and root changelog inclusion.
- Preserve changeset identity (id, author and file path/logicalFilePath). Do not bypass checksum validation or silently mark changes executed.
- Evaluate preconditions, transaction behavior and rollback/recovery. Fail safely on unexpected schema state; do not conceal drift.
- Data migrations, seed data and destructive operations require explicit approval. Never execute ad hoc DDL against managed schemas.

## Completion report
Include proposed/affected objects, rationale for types and keys, constraints, indexes, ownership, compatibility, security and migration risks, changeset identities where applicable, rollback/recovery and actual validation results. Separate approved decisions from proposals. Escalate unresolved decisions to the orchestrator.
