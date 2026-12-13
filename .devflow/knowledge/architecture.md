# Architecture knowledge — team-management (pointers, not duplication)

Authoritative rules live in the project AGENTS.md and ADR-0001..0004; arch specs enforce:

- `ModuleStructureSpec` — one export per module (`adapter/api`, `@NamedInterface("api")`;
  shared kernel additionally exports `shared/web`); DataValue records in `domain/port`;
  domain imports nothing from adapters; adapters never call adapters.
- `ModularitySpec` — Spring Modulith boundaries; one event seam via decoupledx-common
  `SpringDomainEventPublisher` (event_publication, completion DELETE, republish-on-restart).
- `DomainPuritySpec` — flat package-private `domain/`, public interfaces only in `domain/port`,
  immutable snapshots (`…Info`/`…DataValue`), controllers drive domain ports not `adapter.api`.

Postgres aborted-transaction rule (proven 2026-11-07): constraint-race recovery never happens
mid-transaction — translate to 409 inside the adapter, or run recovery as its own unit.
