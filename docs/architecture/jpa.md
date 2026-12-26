# JPA

`telescope-jpa` is the entity end of the mapping layer. Core holds no persistence code: it asks questions through two
`ServiceLoader` SPIs, and this module answers them for JPA. This page is for changing either side. The user's view is
[the module's README](../../jpa/README.md) and [changing an entity](../changing-an-entity.md).
[← AGENTS.md](../../AGENTS.md)

## How it plugs in

The module compiles against the Jakarta Persistence API and Hibernate, both `compileOnly` and `requires static`, and
registers:

- `LoadedContainers` as core's `ContainerCopy.Policy`. Core asks the policy how to copy a container, which property of
  an element points back at its owner, which properties the provider fills, which properties refer to another entity and
  how to make that reference, which property is the version, and which unique constraint a refused write broke. Core
  refuses two active policies at once.
- `HibernateProxies` as core's `ProxyResolver`, which resolves a Hibernate proxy to its entity class without
  initialising it. Hibernate's types are looked up by name, so the resolver is inactive without Hibernate. Core reaches
  the resolvers through `internal`'s `ProxyClasses` SPI, which keys the bean caches on the entity class.
- `HibernateConstraints` as a Hibernate `Integrator`, which reads the unique constraints of each session factory so a
  duplicate can be named by its one property.

`HibernateConstraints` and `HibernateVersions`, which makes the version increment below, are the classes that link
Hibernate; each is loaded only where Hibernate is present.

Each answer is inactive where what it consults is absent. `LoadStates` touches the persistence API only once it knows it
is on the class path, and never asks about a container whose class is in `java.base`, which is never a provider's lazy
collection. Both starters depend on this module, so an application with JPA gets it with no setup and one without JPA
gets it inactive.

## What the policy decides

- **Copying.** A container the provider reports as not loaded is shared, so mapping an entity never loads a lazy
  collection. A loaded one is copied.
- **Back-references.** `MappedBy` reads `@OneToMany(mappedBy)`. The owner's write points each element it adds at the
  owner, and clears the reference on an element it takes out where the owner has no remover.
- **Generated properties.** An identifier with a generator and a `@Version` are the provider's; no word writes them.
- **References.** `References` reads a `@ManyToOne`, or an owning `@OneToOne`. A source naming the entity by identifier
  is written as `EntityManager.getReference`, with no query. The `EntityManager` is a service the mapper needs, bound
  like any other. The references of one call are checked to exist together, in one query.
- **Held collections.** The policy says whether a container the entity holds takes writes where it is, as a managed
  collection does, and whether it may be replaced through its setter, which an entity's may not. It says whether a
  list's order is stored (`OrderColumns`) and whether the provider can reorder it in place (`JoinTableOrder`). Which
  held element a sent one is, is not the module's to decide: an updater's `each(...)` with `matching(...)` decides it,
  in core's `Matching`, the same with or without JPA.
- **Versions.** The policy says which property is the `@Version`, so no word writes it. Comparing a version the client
  sent with the held one is the service's job: it throws `StaleEditException`, the module's one exported type, which
  both starters answer with 409. A write that changes a `mappedBy` collection of a versioned owner has the owner's
  version incremented once, at the end of the next flush (`InverseVersions`), since the provider increments it only for
  a collection the owner maps.

## The processor reads the same facts

The processor cannot call the policy, so `MirrorLinks` in `codegen` reads the same annotations through
`javax.lang.model`, by their names, and only when telescope-jpa is on the compile class path. The decisions both sides
take from those facts are in `internal/pairing`: `EntityFacts`, `GeneratedProperties`, `ReferenceShapes` and
`CollectionLinks`. A generated mapper calls `ContainerCopy`, which asks the registered policy at run time, so both paths
copy, write and refuse alike.

## Testing

- `MapEntitiesTest`, `ApplyEntitiesTest`, the reference tests and others count statements through Hibernate's
  statistics, so a change that loads a lazy collection or adds a query shows up as a number.
- `testWithoutTheModule` runs `WithoutTheModuleTest` with the module's classes off the class path, the same mappings
  with no policy registered.
- `jpa:imageTest` reruns the suite with the native-image property set, since the proxy accessors take the `MhAccessors`
  branch inside an image.
- `codegen:testWithoutJpa` runs the back-reference tests with telescope-jpa off the class path.
- The Spring starter's `testWithJpa` and `testWithHibernate` cover the starter with the persistence API present.
