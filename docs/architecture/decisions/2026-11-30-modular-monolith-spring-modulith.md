# Enforce module boundaries with Spring Modulith

- **Status:** accepted
- **Type:** architecture
- **Date:** 2026-11-30
- **Deciders:** team
- **Spec refs:** 2.1.1, 2.1.3, 3.8 ("Modulstruktur nach 2.1.3")

## Context
The spec prescribes a modular monolith with modules as Java packages. Four people work in parallel with
AI agents. Agents take shortcuts across packages unless something stops them, and code review alone
won't reliably catch it under time pressure.

## Decision
- Use **Spring Modulith 2.x** (compatible with Spring Boot 4). Each direct sub-package of `de.immomaster`
  is an application module. Only its top-level package is public API; sub-packages are internal.
- Each module declares its allowed dependencies in `package-info.java`
  (`@ApplicationModule(allowedDependencies = {...})`) exactly as in
  [overview.md §2](../overview.md#2-allowed-dependencies-between-modules).
- A test `ModularityTests` calls `ApplicationModules.of(ImmoMasterApplication.class).verify()` and runs in CI.
- Cross-module reactions use Modulith events (`@ApplicationModuleListener`).

## Consequences
- Boundary violations fail the build, so agents get immediate, objective feedback.
- Changing the dependency graph requires an accepted Architecture Change Proposal (owner approval).
- Slight overhead: DTOs at module borders instead of passing entities around.
