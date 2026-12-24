# ADR-0030: Telescope begins when it is handed objects and ends when it hands one back

**Status:** Accepted · **Date:** 2026-12-24 · Supersedes ADR-0020, ADR-0021 and ADR-0025

## Context

ADR-0020, ADR-0021 and ADR-0025 let a handler return an entity and name the response type in an annotation, and take a
domain type while an annotation named the type on the wire. To keep that promise the starters did what the web framework
already does: they routed through composed annotations, read and validated request bodies, chose the type a body is
written as, wrapped Spring MVC's return-value handlers and argument resolvers and added a response filter and a body
reader to Quarkus REST, placed an advice inside the transaction proxy or an interceptor inside `@Transactional` to map
before the commit, scanned resource methods at build time and registered their wire types for reflection, and rewrote
springdoc's and SmallRye's API documents. Each of those copies a piece of the framework, follows its internals from
release to release, and leaves the handler's signature saying something other than what the client receives.

## Decision

Telescope begins when it is handed objects and ends when it hands one back.

1. **A handler calls its mapper.** Both starters register every mapper field as a bean of its own generic type, bound to
   the services its rows call. A handler injects the bean and calls it, and declares the type it answers:
   `return receipt.forward(service.change(number, changes))`.
2. **The starters answer telescope's own refusals, and nothing else of the request.** A `StaleEditException` answers
   409, a `RefusedValueException` 422 naming the field, and a duplicate telescope-jpa reads as one property's 409, each
   from a resolver or an exception mapper the application's own handler overrides. They route nothing, read and write no
   body, choose no response type, document no API, and take no place in a transaction.
3. **Where to map is the application's.** Inside the transaction, after a flush when the response shows the version, and
   an asynchronous result where it arrives: telescope-jpa's README says why, and a test on each framework shows each
   case.

## Consequences

- The mapped-body annotations, `TelescopeRequest`, `TelescopeEndpoints` and its startup block, the pair lookup that fell
  back to the same-name forward mapping, the springdoc customizer, the second SmallRye OpenAPI scan and the build-time
  scan of resource methods are gone, with `EndpointMapper` in core. A handler that returned an entity now maps it and
  returns the response type, which the framework and its API document read as they read any return type.
- A pair with no mapper field is mapped through a field or a `Telescope.mapperForward` the application declares; nothing
  finds one for it.
- A native image needs no wire type registered by telescope: a type a handler declares is one Quarkus sees. The
  extension still registers telescope's service providers and the method references `@Bridge` rows decode, which the
  field beans need.

- The Jackson module goes by the same rule (2026-12-24): with it, the code said `Customer` while the wire carried
  `CustomerCard`, and the mapping ran inside Jackson where no call showed it. A handler reads and writes its wire types
  and calls a mapper; `JsonBinder` and `@FromJson`, which read JSON into the object a caller asks for, stay.

- The mapper registry goes by the same rule (2026-12-24): a lookup by pair answered a question no caller asks once a
  mapper is a bean it injects, and refused two mappers of one pair, which are ordinary. Each is a bean named after its
  field; an injection with two candidates is the container's own error.

## Alternatives considered

- **Keeping the annotations in a module of their own.** Rejected: the code and its coupling to each framework's
  internals stay, only in another artifact.
