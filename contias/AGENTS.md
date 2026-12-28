# Contias coding conventions

These conventions apply to Contias alongside the repository root guidance.

## Angular

- Organize application code under `frontend/src/app/features/` by workflow
  and keep each component close to its template and feature-specific services.
  Keep application infrastructure in `core/` independent of features.
- Keep HTTP calls in typed feature API services (`*-api.ts`). Keep transport
  separate from display formatting and keep components focused on interaction
  and presentation. Configure the HTTP provider in the application bootstrap.
- Give each piece of state one owner. For example, the invoice form owns
  selected category codes and the picker owns search state. Prefer derived
  values to copies that must be synchronized.
- Scope load errors to the individual request so a failed load cannot end the
  route stream. Cancel superseded work and clean up subscriptions. Preserve
  strict TypeScript and Angular template checking.

## Java and Spring Boot

- Keep `Contias` in the `pt.contias` root for Spring Boot discovery. Use
  `controller` for HTTP and exception mapping, `service` for use cases and
  transaction boundaries, `repository` for persistence, `entity` for persisted
  state, and `dto` for boundary contracts. Keep scheduling separate from SQL
  and processing.
- Use constructor injection for required collaborators. Controllers validate
  request DTOs and delegate to services. Map request DTOs to domain values at
  the service boundary before changing entities. Keep entity fields
  encapsulated and expose behavior through named operations.
- Preserve the worker's PostgreSQL session lock on one connection across
  independent commits. Keep OCR and AI calls outside long-running database
  transactions. Preserve rollback behavior and log successful writes after
  commit.

## Automated verification

- Run `./mvnw test` from `backend/`. The architecture test checks package cycles
  and dependency direction. Integration tests cover transactions and worker
  behavior with disposable PostgreSQL through Testcontainers.
- Run `npm run build` from `frontend/`. It runs the Angular boundary check
  before compilation. Use `npm run check:architecture` to run that check alone.
- Run the relevant Playwright tests with `npm test` from `frontend/` against
  a disposable Contias instance. The tests cover route recovery and request
  cancellation among other workflows. Use the README for local setup and
  the optional real OCR test.
