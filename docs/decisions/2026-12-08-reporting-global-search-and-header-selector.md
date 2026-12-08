# Global search lives in reporting; the header's property selector gets its data from masterdata

- **Status:** accepted
- **Type:** module
- **Date:** 2026-12-08
- **Deciders:** Borys (architecture owner, reporting lead), Lukas (masterdata lead), Rawand (lease lead), see #272
- **Spec refs:** 3.5 (header with property selector and global search, figure 7), 3.3.1, T-26

## Context
Chapter 3.5 asks for a header on every page with a property selector and a global search for persons,
leases and units. The search reads data of masterdata and lease, the selector data of masterdata, and the
header itself is the shared layout (`templates/layout/main.html`), which belongs to no module. `common` may not
depend on masterdata (overview.md §2), so neither part can live there.

## Decision
- **Search in `reporting`** (`GET /search`, `reporting.internal.GlobalSearch`, `reporting.web`). `reporting` is
  the only module that may already use both masterdata and lease, so no new dependency direction is needed.
  It uses only public APIs: `PersonService.search`, `LeaseService.findByLeaseNumber`,
  `RentalUnitService.searchByCode`, `PropertyService`. No SQL across module tables.
- The results show name, lease number, unit code and property, **never an IBAN**, so MANAGEMENT sees nothing
  that would have to be masked (3.3.1, T-26).
- **Property selector data from `masterdata`:** `masterdata.web.HeaderPropertiesAdvice` (a `@ControllerAdvice`
  for all of `de.immomaster`) puts two model attributes on every page:
  - `layoutProperties`: the active properties (plus the page's property if it is inactive), or null without a
    login, on the error page, or if the database fails;
  - `layoutPropertyId`: the property of the current `/properties/{id}…` path, for the preselection.

  `GET /properties/select?propertyId=` (masterdata) redirects to the property's occupancy page, or to
  `/properties` for "Alle Liegenschaften".
- **Header markup** in the shared layout renders the selector only if `layoutProperties` is set, and the search
  field only for a logged-in user.

## Consequences
- **Hidden dependency:** the shared layout, and so every module's pages, depends on the model attributes
  `layoutProperties` and `layoutPropertyId`, which a masterdata class fills in. Spring Modulith can't see this
  dependency. Renaming or removing these attributes, or narrowing the advice's `basePackages`, silently removes
  the selector from the header; change them only together with `layout/main.html`.
- Known Release 1 limits, accepted by the architecture owner: the lease search matches only the exact lease
  number; more than 25 hits per kind are cut off with a link to the paged lists instead of being paged on the
  search page.
- Extending the search to other modules' data means calling their public APIs from reporting, as long as the
  dependency directions allow it; otherwise it needs a proposal.
