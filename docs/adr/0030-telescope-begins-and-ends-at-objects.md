# ADR-0030: Telescope begins when it is handed objects and ends when it hands one back

**Status:** Accepted · **Date:** 2026-12-24 · Supersedes ADR-0020 and ADR-0021

## Context

ADR-0020 and ADR-0021 let a Spring MVC handler return an entity and name the response type in an annotation, and take a
domain type while an annotation named the type on the wire. To keep that promise the starter did what Spring MVC already
does: it routed through composed annotations, read and validated request bodies, chose the type a body is written as,
wrapped the adapter's return-value handlers and argument resolvers, placed an advice inside the transaction proxy to map
before the commit, and rewrote springdoc's API documents. Each of those copies a piece of Spring MVC, follows its
internals from release to release, and leaves the handler's signature saying something other than what the client
receives.

## Decision

Telescope begins when it is handed objects and ends when it hands one back.

1. **A handler calls its mapper.** The starter registers every mapper field as a bean of its own generic type, bound to
   the services its rows call, beside the `Mapper` registry and the Jackson module. A handler injects the bean and calls
   it, and declares the type it answers: `return receipt.forward(service.change(number, changes))`.
2. **The starter answers telescope's own refusals, and nothing else of the request.** A `StaleEditException` answers
   409, a `RefusedValueException` 422 naming the field, and a duplicate telescope-jpa reads as one property's 409, each
   from a resolver the application's own handler overrides. It routes nothing, reads and writes no body, chooses no
   response type, documents no API, and takes no place in a transaction.
3. **Where to map is the application's.** Inside the transaction, after a flush when the response shows the version, and
   an asynchronous result where it arrives: telescope-jpa's README says why, and a test shows each case.

## Consequences

- The mapped-body annotations, `TelescopeRequest`, the startup list of mapped bodies, the pair lookup that fell back to
  the same-name forward mapping, and the springdoc customizer are gone. A handler that returned an entity now maps it
  and returns the response type, which Spring MVC and springdoc read as they read any return type.
- A pair with no mapper field is mapped through a field or a `Telescope.mapperForward` the application declares; nothing
  finds one for it.

## Alternatives considered

- **Keeping the annotations in a module of their own.** Rejected: the code and its coupling to Spring MVC's internals
  stay, only in another artifact.
