---
name: tayt-api
description: Design, author, lint, and review OpenAPI 3.1 specifications following Google API Improvement Proposals (AIPs) and hardened to the OWASP API Security Top 10 (2023). Use whenever designing RESTful resource-oriented APIs, writing or editing OpenAPI 3.1 YAML contracts, modeling hierarchical resources, standard CRUD, pagination, filtering, field masks, batch methods, custom :verb methods, soft delete, ETags, idempotency, AIP-193 RFC 9457 ProblemDetail errors, OWASP API security controls, or auditing specs for AIP-180 backwards compatibility and codegen readiness.
---

# API Development Skill

Apply Google API Improvement Proposals (AIPs) and OWASP API Security Top 10 (2023) controls to contract-first OpenAPI 3.1+ specifications. This convention produces consistent resource-oriented HTTP/JSON APIs, clean JSON Schema Draft 2020-12 contracts for typed server and client codegen, and verifiable security boundaries in CI.

## When to Use

- Designing new resource hierarchies, endpoints, or public/internal HTTP API surfaces.
- Writing, refactoring, or reviewing OpenAPI 3.1+ YAML specs, component schemas, webhooks, or shared parameter libraries.
- Translating Google AIP patterns (standard CRUD, custom `:verb` methods, pagination, filtering, `updateMask`, ETags, soft delete, batch calls, or LROs) into OpenAPI 3.1 and JSON Schema 2020-12.
- Modeling AIP-193 canonical errors on top of RFC 9457 `ProblemDetail` (`application/problem+json`).
- Hardening API contracts against OWASP API Top 10 (2023) risks or checking AIP-180 backwards compatibility in CI.

## Core Design Rules

### 1. Document Header, Versioning, and Inventory (AIP-185, OWASP API8/API9)

Treat the OpenAPI document as the single authoritative inventory of every deployed HTTP API route.

- Set `openapi: 3.1.2` (or whichever 3.1+ version is being used) and `jsonSchemaDialect: https://spec.openapis.org/oas/3.1/dialect/base`.
- Place the major version in the path prefix (`/v1/...`, or a mounted prefix such as `/api/v1/...` when sharing an origin with a web app), never in custom headers or media types.
- Declare only `https://` production URLs in `servers` (API8) and isolate non-production environments so debug or operational health endpoints never ship under public API prefixes (API9).
- Document every deployed route in the spec and enforce 1:1 runtime route-to-spec parity in CI so shadow or forgotten endpoints cannot exist (API9).

### 2. Resource Names, Hierarchy, and Casing (AIP-121, 122, 123, 140)

Model the API around hierarchical nouns with canonical relative resource names rather than opaque IDs or HATEOAS link wrappers.

- **Canonical `name` field:** Declare `name` as the first property on every resource schema. Store the relative resource name without any transport or version prefix (for example, `publishers/lacroix/books/les-miserables`). Never emit `_links`, `selfLink`, etc. In some cases JSON-LD-style `id` and `type` fields may be added.
- **System `uid` field:** When a resource needs a stable immutable surrogate key across renames or soft deletes, expose `uid` (`type: string`, `format: uuid`, `readOnly: true`).
- **Collection identifiers:** Use concise American English plural nouns in `lowerCamelCase` matching `^[a-z][a-zA-Z0-9]*$` (for example, `publishers`, `books`, `bookReviews`). Never use `kebab-case` or `snake_case` in collection segments. Keep collection identifiers unique within any single resource path.
- **Resource IDs:** User-specified IDs must conform to lowercase RFC-1034 DNS labels (`^[a-z]([a-z0-9-]{0,61}[a-z0-9])?$`, max 63 characters) and must not require UUIDs. Server-generated IDs must be URL-safe ASCII strings of at most 63 characters (and at least 3 characters for ones that are user generated, but the _server_ may have some that are less than 3 so this does not directly impact the API specification).
- **Uniform `lowerCamelCase` wire naming:** Following ProtoJSON HTTP transcoding, use `lowerCamelCase` consistently across JSON object keys, query parameters (`pageSize`, `updateMask`, `orderBy`), `updateMask` paths, `filter` fields, and `orderBy` clauses so typed server and client DTOs map 1:1. Never start a word segment with a digit so `snake_case` and `lowerCamelCase` round-trip losslessly.
- **Path template translation:** OpenAPI 3.1 supports RFC 6570 Level 1 `{identifier}` templates, not Google's `{name=publishers/*/books/*}` multi-segment syntax. Expand each wildcard segment into a reusable `in: path` parameter (`{publisher}`, `{book}`) referenced from `components.parameters`.

### 3. Standard Methods, Singletons, Batch, and Custom Methods (AIP-127, 130-136, 156, 164, 231)

Choose methods in AIP-130 preference order: standard CRUD methods first, standard batch methods second, custom `:verb` methods last. Restrict HTTP verbs to `GET`, `POST`, `PATCH`, and `DELETE` (only `PUT` when required for external compatibility; allow `OPTIONS` for CORS preflight).

| AIP Pattern | HTTP Verb & Example OpenAPI Path | `operationId` | Request Body | Success Response |
| :--- | :--- | :--- | :--- | :--- |
| **Get** (AIP-131) | `GET /v1/publishers/{publisher}/books/{book}` | `getBook` | None | `200 OK` (`Book`) |
| **List** (AIP-132) | `GET /v1/publishers/{publisher}/books` | `listBooks` | None | `200 OK` (`ListBooksResponse`) |
| **Create** (AIP-133) | `POST /v1/publishers/{publisher}/books` | `createBook` | `BookCreate` (flat) | `201 Created` (`Book` + `Location`) |
| **Update** (AIP-134) | `PATCH /v1/publishers/{publisher}/books/{book}` | `updateBook` | `BookPatch` (flat) | `200 OK` (`Book`) |
| **Delete, hard** (AIP-135) | `DELETE /v1/publishers/{publisher}/books/{book}` | `deleteBook` | None | `204 No Content` |
| **Delete, soft** (AIP-164) | `DELETE /v1/publishers/{publisher}/books/{book}` | `deleteBook` | None | `200 OK` (`Book`, `state: DELETED`) |
| **Undelete** (AIP-164) | `POST /v1/publishers/{publisher}/books/{book}:undelete` | `undeleteBook` | `{}` (or `etag`) | `200 OK` (`Book`) |
| **Singleton** (AIP-156) | `GET` / `PATCH /v1/publishers/{publisher}/config` | `getPublisherConfig` / `updatePublisherConfig` | None / `*Patch` | `200 OK` (`PublisherConfig`) |
| **BatchGet** (AIP-231) | `GET /v1/publishers/{publisher}/books:batchGet` | `batchGetBooks` | None (`names` query) | `200 OK` (`BatchGetBooksResponse`) |
| **Custom** (AIP-136) | `POST /v1/publishers/{publisher}/books/{book}:archive` | `archiveBook` | `ArchiveBookRequest` | `200 OK` (`Book` or `*Response`) |
| **Long-Running** (AIP-151) | Any async `POST`/`PATCH`/`DELETE` | Same as method | Same as method | `202 Accepted` (`Operation`) |

Enforce these method semantics across operation specs and implementations:

- **List and Pagination (AIP-132, 158, 159, 160, 217):** Paginate every collection from day one (adding pagination later is breaking). Define optional `pageSize` (`int32`, `minimum: 0`, document default and max; coerce values above max down to max; reject negatives with `400 INVALID_ARGUMENT`) and opaque `pageToken` query parameters. Return `{ <collectionPlural>, nextPageToken, totalSize? }`; omit or empty `nextPageToken` only at end-of-collection. For `filter` (AIP-160; note `OR` binds tighter than `AND`) and `orderBy` (`"publishTime desc, displayName"`), document the exact allowlisted filterable and sortable fields and reject disallowed fields with `400 INVALID_ARGUMENT`. Permit `-` cross-parent wildcards (`/v1/publishers/-/books`) only when scoped to caller authorization, adding `unreachable` when partial failures can occur.
- **BatchGet vs. List (AIP-231):** Use `:batchGet` for atomic, consistent multi-key reads via repeated `names` query parameters (`style: form`, `explode: true`, bounded with `minItems: 1` and `maxItems: 100`). Never paginate `:batchGet`, preserve request order, reject mismatched parent prefixes with `400 INVALID_ARGUMENT`, and fail atomically if any requested resource is missing or unauthorized.
- **Create (AIP-133, 155, 163):** Accept a flat resource body (`BookCreate`), never a `{ "book": { ... } }` wrapper. Place optional user-specified ID (`bookId`), UUIDv4 idempotency key (`requestId`, `format: uuid`), and `validateOnly` in query parameters. Return `201 Created` with `Location` and `ETag` headers plus the created resource. Reject duplicate IDs with `409 ALREADY_EXISTS` (or `403 PERMISSION_DENIED` if the caller lacks read access to the existing resource).
- **Update and Field Masks (AIP-134, 154, 161):** Use `PATCH` with an optional `updateMask` query parameter of comma-separated `lowerCamelCase` field paths. Omitted `updateMask` updates all populated body fields; an explicitly empty `updateMask` is a no-op returning the current resource; `*` replaces all mutable fields (disallow `*` on privilege- or billing-bearing resources per API3). Support `allowMissing` upsert only when explicitly needed and authorized. Enforce optimistic concurrency via `etag` in the body (echoed in the `ETag` response header), returning `409 ABORTED` (`ETAG_MISMATCH`) on conflict.
- **Delete and Soft Delete (AIP-135, 164):** Support optional query parameters `etag`, `force` (cascading delete; reject non-empty parents without `force=true` using `400 FAILED_PRECONDITION` unless children are strictly singletons; route large cascades to AIP-151 `202 Accepted` LROs per API4), and `allowMissing` (no-op if absent, ignoring `etag`). Soft-deleted resources return `200 OK` with `state: DELETED`, `deleteTime`, and `expireTime`, paired with `:undelete` (and optional `:expunge`). 
- **Singletons (AIP-156):** Always singular with a static trailing segment (for example, `/v1/users/me` or `/v1/publishers/{publisher}/config`). Never define `Create` or `Delete`; omit `PATCH` if all fields are `OUTPUT_ONLY`.
- **Custom Methods (AIP-136, 216):** Append `:verb` in `lowerCamelCase` to the resource or collection URI. Name `operationId` as `<verb><Noun>` without prepositions (`for`, `by`, `with`), without standard verbs (`Get`, `List`, `Create`, `Update`, `Delete`), and without `Async` (use `LongRunning` if differentiating). Use `GET` only for side-effect-free reads within URL limits; use `POST` for mutations, state transitions, and requests carrying secrets or complex payloads. Return `400 FAILED_PRECONDITION` on invalid state transitions.

### 4. OpenAPI 3.1 / JSON Schema 2020-12, Bounds, and AIP-203 (OWASP API3/API4)

Use native OpenAPI 3.1 / JSON Schema 2020-12 keywords, enforce strict input bounds, and split schemas by operation role so validation is both AIP-compliant and fail-closed against mass assignment.

- **OpenAPI 3.1 idioms:** Use type arrays (`type: ['string', 'null']`) or `oneOf` with `{ type: 'null' }` instead of deprecated `nullable: true`. Use numeric `exclusiveMinimum`/`exclusiveMaximum`, `const`, `examples: [...]` arrays, `$ref` with sibling `description`/`readOnly`, and `oneOf` + `discriminator` for polymorphic payloads. Serialize `int64` values that may exceed `2^53 - 1` as `type: string`, `format: int64` for JavaScript client safety.
- **Mandatory input bounds (API4):** Set explicit `maxLength` on every string (including query parameters like `filter`, `orderBy`, `updateMask`, `pageToken`, `etag`), `maxItems` on every array, `maxProperties` on every map (`labels`, `annotations`, `metadata`), and `minimum`/`maximum` on every numeric field.
- **Fail-closed request schemas vs. forward-compatible responses (API3 + AIP-180 + AIP-203):**
  - `<Resource>` (response): lists all guaranteed output fields in `required`, marks `IDENTIFIER`/`OUTPUT_ONLY` fields `readOnly: true`, and omits `additionalProperties: false` so clients tolerate additive AIP-180 fields while servers construct responses from explicit allowlisted projections (use AIP-157 `view` enums such as `BASIC`/`FULL` when fields have different authorization tiers).
  - `<Resource>Create` (`POST` body) and `<Resource>Patch` (`PATCH` body): flat resource shapes with **`additionalProperties: false`** to prevent mass assignment (API3). `<Resource>Create` lists AIP-203 `REQUIRED` inputs in `required`; `<Resource>Patch` omits `required` so partial updates validate cleanly. If supporting raw round-tripping of fetched resources per AIP-203, strip **only** that resource's documented `OUTPUT_ONLY`/`IDENTIFIER` keys prior to strict validation; never disable unknown-property rejection globally.

| AIP-203 Behavior | OpenAPI 3.1 Representation | Server & Client Contract |
| :--- | :--- | :--- |
| `IDENTIFIER` | `readOnly: true`, `x-aip-field-behavior: [IDENTIFIER]` | Attached only to `name`; never to foreign-key references. |
| `OUTPUT_ONLY` | `readOnly: true`, `x-aip-field-behavior: [OUTPUT_ONLY]` | Output only; ignored if stripped on round-trip or in `updateMask`. |
| `INPUT_ONLY` | `writeOnly: true`, `x-aip-field-behavior: [INPUT_ONLY]` | Accepted on input (e.g., secret tokens), never returned in responses. |
| `REQUIRED` | In `required` on `<Resource>Create`, `x-aip-field-behavior: [REQUIRED]` | Required non-empty on create; optional on `PATCH` unless updated. |
| `IMMUTABLE` | In `<Resource>` and `<Resource>Create`, `x-aip-field-behavior: [IMMUTABLE]` | Settable on create only; on `PATCH`, ignore if equal, `400 INVALID_ARGUMENT` if changed. |
| `OPTIONAL` | Omitted from `required`, `x-aip-field-behavior: [OPTIONAL]` | May be omitted; document default behavior explicitly. |

Canonical OpenAPI 3.1 pattern incorporating AIPs and OWASP API Top 10 controls:

```yaml
openapi: 3.1.2
info:
  title: Example Resource API
  version: 1.0.0
jsonSchemaDialect: https://spec.openapis.org/oas/3.1/dialect/base
servers:
  - url: https://api.example.com
paths:
  /v1/publishers/{publisher}/books:
    parameters:
      - $ref: '#/components/parameters/PublisherId'
    get:
      operationId: listBooks
      summary: List books for a publisher
      security: [{ oauth2: ['books:read'] }]
      parameters:
        - $ref: '#/components/parameters/PageSize'
        - $ref: '#/components/parameters/PageToken'
        - $ref: '#/components/parameters/Filter'
        - $ref: '#/components/parameters/OrderBy'
      responses:
        '200':
          description: A page of books.
          headers:
            Cache-Control: { schema: { type: string, const: 'no-store' } }
          content:
            application/json:
              schema: { $ref: '#/components/schemas/ListBooksResponse' }
        '400': { $ref: '#/components/responses/ProblemDetail' }
        '401': { $ref: '#/components/responses/ProblemDetail' }
        '403': { $ref: '#/components/responses/ProblemDetail' }
        '429': { $ref: '#/components/responses/RateLimited' }
    post:
      operationId: createBook
      summary: Create a book
      security: [{ oauth2: ['books:write'] }]
      parameters:
        - name: bookId
          in: query
          description: Optional RFC-1034 resource ID (max 63 chars).
          schema: { type: string, maxLength: 63, pattern: '^[a-z]([a-z0-9-]{0,61}[a-z0-9])?$' }
        - $ref: '#/components/parameters/RequestId'
        - $ref: '#/components/parameters/ValidateOnly'
      requestBody:
        required: true
        content:
          application/json:
            schema: { $ref: '#/components/schemas/BookCreate' }
      responses:
        '201':
          description: Created book.
          headers:
            Location: { required: true, schema: { type: string, format: uri-reference } }
            ETag: { required: true, schema: { type: string } }
          content:
            application/json:
              schema: { $ref: '#/components/schemas/Book' }
        '400': { $ref: '#/components/responses/ProblemDetail' }
        '401': { $ref: '#/components/responses/ProblemDetail' }
        '403': { $ref: '#/components/responses/ProblemDetail' }
        '409': { $ref: '#/components/responses/ProblemDetail' }
        '429': { $ref: '#/components/responses/RateLimited' }

  /v1/publishers/{publisher}/books/{book}:
    parameters:
      - $ref: '#/components/parameters/PublisherId'
      - $ref: '#/components/parameters/BookId'
    patch:
      operationId: updateBook
      summary: Partially update a book
      security: [{ oauth2: ['books:write'] }]
      parameters:
        - $ref: '#/components/parameters/UpdateMask'
      requestBody:
        required: true
        content:
          application/json:
            schema: { $ref: '#/components/schemas/BookPatch' }
      responses:
        '200':
          description: Updated book.
          content:
            application/json:
              schema: { $ref: '#/components/schemas/Book' }
        '400': { $ref: '#/components/responses/ProblemDetail' }
        '401': { $ref: '#/components/responses/ProblemDetail' }
        '403': { $ref: '#/components/responses/ProblemDetail' }
        '409': { $ref: '#/components/responses/ProblemDetail' }
        '429': { $ref: '#/components/responses/RateLimited' }

  /v1/publishers/{publisher}/books/{book}:archive:
    parameters:
      - $ref: '#/components/parameters/PublisherId'
      - $ref: '#/components/parameters/BookId'
    post:
      operationId: archiveBook
      summary: Transition an ACTIVE book to ARCHIVED
      security: [{ oauth2: ['books:archive'] }]
      requestBody:
        required: false
        content:
          application/json:
            schema:
              type: object
              additionalProperties: false
              properties:
                etag: { type: string, maxLength: 128 }
      responses:
        '200':
          description: Archived book.
          content:
            application/json:
              schema: { $ref: '#/components/schemas/Book' }
        '400': { $ref: '#/components/responses/ProblemDetail' }
        '401': { $ref: '#/components/responses/ProblemDetail' }
        '403': { $ref: '#/components/responses/ProblemDetail' }
        '409': { $ref: '#/components/responses/ProblemDetail' }
        '429': { $ref: '#/components/responses/RateLimited' }

components:
  securitySchemes:
    oauth2:
      type: oauth2
      flows:
        authorizationCode:
          authorizationUrl: https://auth.example.com/oauth2/authorize
          tokenUrl: https://auth.example.com/oauth2/token
          scopes:
            books:read: Read books
            books:write: Create and update books
            books:archive: Archive books
  parameters:
    PublisherId:
      name: publisher
      in: path
      required: true
      schema: { type: string, maxLength: 63, pattern: '^[a-z]([a-z0-9-]{0,61}[a-z0-9])?$' }
    BookId:
      name: book
      in: path
      required: true
      schema: { type: string, maxLength: 63, pattern: '^[a-z]([a-z0-9-]{0,61}[a-z0-9])?$' }
    PageSize:
      name: pageSize
      in: query
      description: Max items per page (default 50; values above 1000 coerced to 1000).
      schema: { type: integer, format: int32, minimum: 0, maximum: 10000 }
    PageToken:
      name: pageToken
      in: query
      schema: { type: string, maxLength: 512 }
    Filter:
      name: filter
      in: query
      description: AIP-160 filter over allowlisted fields (state, publishTime). Max 10 clauses.
      schema: { type: string, maxLength: 512 }
    OrderBy:
      name: orderBy
      in: query
      description: Comma-separated allowlisted sort fields (publishTime, displayName).
      schema: { type: string, maxLength: 128 }
    UpdateMask:
      name: updateMask
      in: query
      description: Comma-separated allowlisted lowerCamelCase paths to update.
      schema: { type: string, maxLength: 512 }
    RequestId:
      name: requestId
      in: query
      description: Optional UUIDv4 idempotency token (AIP-155).
      schema: { type: string, format: uuid }
    ValidateOnly:
      name: validateOnly
      in: query
      description: When true, validate the request without persisting changes (AIP-163).
      schema: { type: boolean, default: false }
  responses:
    ProblemDetail:
      description: AIP-193 error represented as RFC 9457 ProblemDetail.
      content:
        application/problem+json:
          schema: { $ref: '#/components/schemas/ProblemDetail' }
    RateLimited:
      description: Rate limit or quota exceeded (RESOURCE_EXHAUSTED).
      headers:
        Retry-After: { required: true, schema: { type: integer, minimum: 1 } }
      content:
        application/problem+json:
          schema: { $ref: '#/components/schemas/ProblemDetail' }
  schemas:
    Book:
      type: object
      required: [name, uid, displayName, state, createTime, updateTime, etag]
      properties:
        name:
          type: string
          readOnly: true
          x-aip-field-behavior: [IDENTIFIER]
          pattern: '^publishers/[a-z]([a-z0-9-]{0,61}[a-z0-9])?/books/[a-z]([a-z0-9-]{0,61}[a-z0-9])?$'
          examples: ['publishers/lacroix/books/les-miserables']
        uid: { type: string, format: uuid, readOnly: true, x-aip-field-behavior: [OUTPUT_ONLY] }
        displayName: { type: string, minLength: 1, maxLength: 63, x-aip-field-behavior: [REQUIRED] }
        referenceUrl:
          type: ['string', 'null']
          format: uri
          maxLength: 2048
          pattern: '^https://'
          description: Display-only HTTPS link (not fetched by server).
          x-aip-field-behavior: [OPTIONAL]
        state: { $ref: '#/components/schemas/BookState', readOnly: true, x-aip-field-behavior: [OUTPUT_ONLY] }
        createTime: { type: string, format: date-time, readOnly: true, x-aip-field-behavior: [OUTPUT_ONLY] }
        updateTime: { type: string, format: date-time, readOnly: true, x-aip-field-behavior: [OUTPUT_ONLY] }
        etag: { type: string, maxLength: 128, examples: ['W/"42"'] }
    BookCreate:
      type: object
      additionalProperties: false
      required: [displayName]
      properties:
        displayName: { type: string, minLength: 1, maxLength: 63 }
        referenceUrl: { type: ['string', 'null'], format: uri, maxLength: 2048, pattern: '^https://' }
    BookPatch:
      type: object
      additionalProperties: false
      properties:
        displayName: { type: string, minLength: 1, maxLength: 63 }
        referenceUrl: { type: ['string', 'null'], format: uri, maxLength: 2048, pattern: '^https://' }
        etag: { type: string, maxLength: 128 }
    BookState:
      type: string
      description: Extensible lifecycle state; clients must handle unknown values.
      enum: [STATE_UNSPECIFIED, DRAFT, ACTIVE, ARCHIVED, DELETED]
    ListBooksResponse:
      type: object
      required: [books]
      properties:
        books: { type: array, items: { $ref: '#/components/schemas/Book' } }
        nextPageToken: { type: string }
        totalSize: { type: integer, format: int32 }
```

### 5. Standard Fields, Enums, States, and Time Formats (AIP-126, 142, 148, 216)

- **Standard fields (AIP-148):** Use `name`, `uid`, `displayName` (mutable, non-unique, `<= 63` chars), `title` (formal name), `givenName`/`familyName` (never `firstName`/`lastName`), `createTime`, `updateTime`, `deleteTime`, `expireTime`, `etag`, `annotations`, and `labels`.
- **Enums and lifecycle states (AIP-126, 216):** Use `UPPER_SNAKE_CASE`, begin every enum with `<ENUM>_UNSPECIFIED` (or `STATE_UNSPECIFIED`), document whether values are extensible or frozen, and never name a lifecycle field `status` (reserve `status` for HTTP/error codes). Keep `state` `OUTPUT_ONLY` and mutate it through `:verb` custom methods. Use `-ING` states (`CREATING`, `DELETING`) only for observable asynchronous transitions.
- **Time, durations, and quantities (AIP-140, 141, 142):** Use RFC 3339 UTC `format: date-time` with imperative `{verb}Time` names (`createTime`, `updateTime`, `publishTime` - never `createdAt` or `publishedTime`), `format: date` (`YYYY-MM-DD`, suffix `Date`) for civil dates, wall-clock time plus an explicit IANA `timeZone` string when DST-aware schedules matter, and ISO 8601 `format: duration` (`PT2H30M`; note AIP-160 filter literals use seconds suffix `30s`, `1.5s`). Omit `is` prefixes on booleans unless avoiding a reserved keyword (`isNew`) and suffix raw numeric quantities with their unit.

### 6. OWASP API Top 10 (2023) Security Hardening (AIP-211, API1-API10)

Bake OWASP controls directly into the contract and enforcement layer rather than treating security as post-hoc middleware.

- **Object & Function Authorization (API1, API5, AIP-211):** Enforce deny-by-default authorization on every operation via explicit `security` scopes (require explicit review for any `security: []` public endpoint). Verify object-level permissions and the full parent-child ownership chain on every nested path and `:batchGet` `names` item. Evaluate authentication and permissions **before** checking resource existence or uniqueness so unauthorized callers receive `403 PERMISSION_DENIED` rather than `404` or `409`. Gate elevated modifiers (`force=true`, `:expunge`, `showDeleted=true`, `allowMissing=true`) with dedicated permissions.
- **Authentication & Secret Hygiene (API2):** Use standard OAuth 2.0 / OIDC bearer schemes with strict JWT validation (explicit algorithm allowlist per RFC 8725, `iss`, `aud`, `exp`; never `alg: none`). Never place credentials, API keys, or secret redemption/invitation tokens in URL paths or query parameters (they leak into proxy logs and browser history); accept secrets only in `POST` bodies with `writeOnly: true` (for example, `POST /v1/invitations:redeem` with `{ "token": "..." }`). Require `401` responses on every protected operation.
- **Property Authorization (API3):** Pair `additionalProperties: false` on request schemas with explicit per-role `updateMask` field allowlists (banning `updateMask=*` on sensitive resources) and explicit response projections (`view=BASIC` vs. `FULL`, AIP-157) so callers never read or mutate unauthorized fields.
- **Resource Consumption & Sensitive Business Flows (API4, API6):** Enforce schema size caps, AIP-160 filter depth/clause limits, allowlisted filter/sort fields (forbidding unindexed leading `*` wildcards), request-body size limits, and `429 RESOURCE_EXHAUSTED` with `Retry-After` headers. Mark high-value abuse-prone flows (account/tenant provisioning, scarce-capacity bookings, token redemption, bulk exports) with `x-sensitive-flow: true` requiring tighter velocity limits, mandatory `requestId` deduplication, short `expireTime` TTLs, and anti-automation controls.
- **SSRF, Misconfiguration, and External Consumption (API7, API8, API10):** Constrain client-supplied URLs to `https://` (`maxLength: 2048`). For any server-fetched URL (`x-server-fetched: true`), enforce private/link-local IP blocking, DNS-rebinding checks, and redirect restrictions, and never return raw upstream response bodies or network error strings. Enforce strict `application/json` / `application/problem+json` content types, `Cache-Control: no-store` on authenticated responses, allowlisted CORS, and opaque `5xx` error bodies. Model inbound third-party callbacks under OpenAPI 3.1's top-level `webhooks` object with signature headers and fail-closed schemas, and treat all outbound API responses as untrusted input mapped to sanitized `503`/`504` errors on failure.

### 7. Errors (AIP-193 + RFC 9457 ProblemDetail)

Map AIP-193 canonical error semantics onto RFC 9457 `application/problem+json` (`ProblemDetail`) using standard extension members.

- Populate `type`, `title`, `status`, `detail` (English developer message), and explicit `instance` URI on every error, plus AIP-193 fields `code`, `reason` (`UPPER_SNAKE_CASE`, `^[A-Z][A-Z0-9_]+[A-Z0-9]$`, max 63 chars), `domain`, and `metadata` (carrying dynamic values cited in `detail`). Include `fieldViolations` for `INVALID_ARGUMENT` and `retryDelay` for retryable `429`/`503` errors.
- **Anti-leakage rule (API8):** On `5xx` errors (`INTERNAL`, `UNAVAILABLE`, `DEADLINE_EXCEEDED`), emit only a generic `detail` and an opaque correlation `instance`/trace ID - never stack traces, SQL errors, internal hostnames, or policy names.

| Codes | HTTP `status` | Primary Use |
| :--- | :--- | :--- |
| `INVALID_ARGUMENT` | `400` | Malformed input, unknown field, invalid `filter`/`updateMask`, immutable edit, negative `pageSize`. |
| `FAILED_PRECONDITION` | `400` | Invalid state transition (AIP-216), non-empty parent delete without `force=true`, domain guard. |
| `OUT_OF_RANGE` | `400` | Requested offset or bound exceeds valid range. |
| `UNAUTHENTICATED` | `401` | Missing, expired, or invalid authentication credentials. |
| `PERMISSION_DENIED` | `403` | Authenticated caller lacks permission (checked before existence). |
| `NOT_FOUND` | `404` | Target resource does not exist (and caller is authorized to know). |
| `GONE` | `405` | Target resource has a tombstone that the caller is authorized to see. |
| `ALREADY_EXISTS` | `409` | `Create` collided with an existing resource ID visible to the caller. |
| `ABORTED` | `409` | Concurrency conflict, including `etag` mismatch (AIP-154) or transaction abort. |
| `RESOURCE_EXHAUSTED` | `429` | Rate limit, sensitive-flow velocity cap, or quota exceeded. |
| `INTERNAL` / `UNAVAILABLE` | `500` / `503` | Sanitized server invariant failure (`500`) or transient retryable outage (`503`). |

Other HTTP codes may be used in specialized circumstances or for instance admin APIs. 

```yaml
components:
  schemas:
    ProblemDetail:
      type: object
      required: [type, title, status, detail, instance, code, reason, domain]
      properties:
        type: { type: string, format: uri, maxLength: 2048 }
        title: { type: string, maxLength: 128 }
        status: { type: integer, format: int32, minimum: 400, maximum: 599 }
        detail: { type: string, maxLength: 1024 }
        instance: { type: string, format: uri-reference, maxLength: 512 }
        code:
          type: string
          enum:
            - INVALID_ARGUMENT
            - FAILED_PRECONDITION
            - OUT_OF_RANGE
            - UNAUTHENTICATED
            - PERMISSION_DENIED
            - NOT_FOUND
            - ALREADY_EXISTS
            - ABORTED
            - RESOURCE_EXHAUSTED
            - INTERNAL
            - UNIMPLEMENTED
            - UNAVAILABLE
            - DEADLINE_EXCEEDED
        reason:
          type: string
          maxLength: 63
          pattern: '^[A-Z][A-Z0-9_]+[A-Z0-9]$'
        domain: { type: string, maxLength: 253 }
        metadata:
          type: object
          maxProperties: 16
          additionalProperties: { type: string, maxLength: 256 }
        fieldViolations:
          type: array
          maxItems: 50
          items:
            type: object
            required: [field, description]
            properties:
              field: { type: string, maxLength: 256 }
              description: { type: string, maxLength: 512 }
        retryDelay: { type: string, format: duration, maxLength: 64 }
```

### 8. Backwards Compatibility, Deprecation, and CI Governance (AIP-180, OWASP API9)

Treat any published major version (such as `/v1`) as strictly additive-only.

- **Backwards-compatible:** Adding optional request inputs, response fields, enum values, new paths/custom methods, or relaxing `REQUIRED` to `OPTIONAL`.
- **Breaking (requires new major version):** Removing/renaming paths, parameters, properties, or enum values; narrowing types/nullability; making an existing input `REQUIRED`; changing `name` patterns; or adding pagination to an existing unpaginated `List` endpoint.
- **Deprecation lifecycle (API9):** Mark retiring operations or properties `deprecated: true` and emit standard RFC 8594 `Deprecation` and `Sunset` response headers ahead of removal.

## Verification Checklist

Run these checks before approving any OpenAPI 3.1 contract change:

- Lint with `redocly lint openapi.yaml` or `spectral lint openapi.yaml --fail-severity=warn` using OpenAPI 3.1 + AIP + OWASP rulesets (zero errors/warnings).
- Run `oasdiff breaking main:openapi.yaml openapi.yaml` to enforce AIP-180 backwards compatibility.
- Verify via grep/rules that there are zero uses of `nullable: true`, HTTP `put:`, `createdAt`, `updatedAt`, `_links`, `@context`, `http://` production `servers`, or request schemas missing `additionalProperties: false`.
- Confirm every operation defines explicit `security`, `operationId`, bounded input schemas (`maxLength`/`maxItems`/`maxProperties`/`minimum`/`maximum`), and `401`/`403`/`429` `application/problem+json` responses.
- Run CI route-parity tests comparing live registered HTTP routes against the OpenAPI spec (zero undocumented endpoints, API9).
- Run automated multi-user contract tests covering cross-tenant/cross-user BOLA, mass-assignment rejection (BOPLA), unprivileged function calls (BFLA), `updateMask` allowlists, rate-limit `429` handling, and sanitized `5xx` responses.

## Gotchas

- **Prefixing `name` with `/v1/` or `/api/v1/`:** Under AIP-122, `name` is the relative resource name (`publishers/lacroix/books/les-miserables`), never an HTTP path or full URL.
- **Leaking OpenAPI 3.0 keywords into 3.1:** `nullable: true`, boolean `exclusiveMinimum: true`, and singular `example` violate JSON Schema 2020-12 and break 3.1 codegen.
- **Copying `google.api.http` multi-segment templates verbatim:** `/v1/{name=publishers/*/books/*}:archive` is invalid in OpenAPI 3.1 (RFC 6570 Level 1); expand into discrete `{publisher}` and `{book}` path parameters.
- **Putting secret tokens in URL paths or query strings:** Paths like `/v1/invitations/{secretToken}:redeem` leak credentials into proxy logs and browser history (API2); send secrets in `POST` bodies with `writeOnly: true`.
- **Disabling `additionalProperties: false` on writes to appease AIP-203:** Leaving request schemas open invites mass assignment (API3). Keep `additionalProperties: false` on create/patch schemas and, if round-tripping is supported, strip only documented `OUTPUT_ONLY`/`IDENTIFIER` keys before validation.
- **Allowing unbounded `updateMask=*` or AIP-160 `filter` queries:** Wildcard masks enable BOPLA on restricted fields (API3) and arbitrary filters/sorts enable database CPU exhaustion (API4); always enforce per-role field allowlists and complexity caps.
- **Reusing `<Resource>` directly as a `PATCH` body:** Required output fields on `<Resource>` cause validators to reject valid partial patches; always pair `PATCH` with `<Resource>Patch` having no `required` array.
- **Confusing `List` with `:batchGet`:** `List` paginates, filters, and ignores missing keys; `:batchGet` takes bounded `names`, never paginates, preserves order, verifies parent ownership, and fails atomically.
- **Misordering AIP-160 `AND` / `OR` precedence:** `OR` binds tighter than `AND` (`a AND b OR c` means `a AND (b OR c)`); document this and encourage explicit parentheses.
- **Leaking existence or internals in errors:** Returning `404`/`409` before permission checks leaks object existence (AIP-211 / API1), and putting stack traces or SQL messages into `5xx` `ProblemDetail` leaks internals (API8).
