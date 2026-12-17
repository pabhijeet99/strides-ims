# System Architecture

Strides Market Intelligence is built on the Technoboost starter pack (Spring Boot 4.1 / Java 25 API, Vite / React 19 client, PostgreSQL). The starter's authentication, user management, audit logging and project layout were kept; market-intelligence modules were added beside them.

## Overview

```
Browser (React 19 SPA, Vite)
   │  HTTPS, JWT bearer token
   ▼
Spring Boot API  (/api/v1)
   ├─ Security: JWT filter, role checks (@PreAuthorize), auth rate limit, CORS
   ├─ Controllers  ──► AuditAspect (every call → audit_logs)
   ├─ Services
   │    imports      ExcelSheetReader (SAX) → ImportEngine (validate, normalise) → ImportProcessor (bulk load, reconcile)
   │    market       analytics queries (KPIs, trends, portfolio, competitors, channels, forecast, anomalies, risks)
   │    masterdata   metadata-driven CRUD for 11 reference entities, bulk upload, export
   │    workflow     maker-checker approval requests, e-signature decisions, handlers per request type
   │    ai           AssistantService, InsightService, AiGateway → Anthropic / OpenAI / Azure OpenAI providers
   │    report       report catalogue, preview, Excel export (XlsxWriter, SXSSF streaming)
   │    system       notifications, settings, record history, data scope, global search
   ▼
PostgreSQL 17  (Flyway migrations V1–V4)
File store  backend/data/imports  (uploaded workbooks, read-only, SHA-256 recorded)
```

## Backend layers

| Layer | Package | Notes |
|---|---|---|
| Controllers | `controller`, `audit`, starter controllers | Thin; validate input, check roles (`controller/Roles.java`), wrap results in `ApiResponse`. |
| Services | `imports`, `market`, `masterdata`, `workflow`, `ai`, `report`, `system` | Business rules and transactions. Analytics and bulk loads use `NamedParameterJdbcTemplate` for set-based SQL; starter entities use JPA. |
| Persistence | `repository`, `entity`, Flyway SQL | Normalised schema; see DATABASE_DESIGN.md. |
| Cross-cutting | `config`, `security`, `exception`, `common` | JWT, CORS, async executors (`aiExecutor`, import executor), global error handling, JSON helper, Excel writer. |

### Request flow example (master data change)

1. Data steward `PUT /api/v1/master-data/molecules/57` with values, version and justification.
2. `MasterDataService.requestUpdate` validates and diffs against the current version, then `ApprovalRequestService.create(MASTER_UPDATE, …)` stores the request. Nothing in the master table changes.
3. An approver opens the request and `POST /approvals/5/decision` with password and comment. `ApprovalDecisionService.decide` re-checks the password (electronic signature), refuses if the approver is the requester, then calls `MasterDataApprovalHandler.apply`, which applies the change with an optimistic version check.
4. `HistoryService` writes before/after values; `NotificationService` informs the requester; `AuditAspect` has logged both API calls.

### Import pipeline

1. Upload (`POST /imports`, max 50 MB, .xlsx only). The file is stored unchanged, made read-only and fingerprinted with SHA-256.
2. Asynchronous validation: SAX streaming read (27k rows × 73 columns in seconds), header layout detection (`ImportLayout`), per-row rules (`ImportEngine`), issues saved to `imp_issue`.
3. Valid rows are bulk-loaded into staging state under the batch; totals of every MAT year and month are computed from the source rows and from the database and compared (reconciliation MATCHED / MISMATCH).
4. Steward submits; an approver signs; the batch becomes PUBLISHED and supersedes the previous one. Analytics always read the published batch (`BatchContext`).
5. On publication `InsightService` regenerates insights asynchronously.

On first start in the dev profile, `ImportBootstrapRunner` loads the client workbook once (system-approved, recorded as such) so the application has data.

## Frontend

| Area | Files |
|---|---|
| Shell | `components/Layout.jsx` (role-aware sidebar, breadcrumbs, global search with Ctrl+K, notifications bell, theme toggle, user menu) |
| Design system | `styles/index.css` (light and dark tokens, layout, tables, badges, modals, drawers, toasts, skeletons, print rules), `components/ui.jsx` |
| Data grid | `components/DataGrid.jsx` (client or server mode: search, sort, paging, skeleton rows, empty state) |
| Charts | `components/charts.jsx` (Recharts; one axis per chart, entity-fixed colours, legend for 2+ series, tooltip, chart/table switch) |
| State | `contexts/AuthContext.jsx` (starter), `contexts/UiContext.jsx` (theme, toasts, shared analytics filters) |
| API | `api/axiosClient.js` (starter, token refresh), `api/market.js` (all module endpoints, Excel download helper) |
| Pages | one file per screen in `pages/`; routes in `App.jsx`; `ProtectedRoute` checks sign-in and permission |

Charts are code-split into their own bundle (`vite.config.js`).

## Runtime topology

| Environment | Database | API | UI |
|---|---|---|---|
| Local (this PC) | Portable PostgreSQL 17 on :5432 (`D:\Technoboost\tools\pgdata`) | `./mvnw spring-boot:run` on :8080, profile `dev` | `npm run dev` on :5173 proxying `/api` |
| Production (proposed) | Managed PostgreSQL 17 with backups and encryption at rest | Container or VM, profile `prod`, secrets from a vault | `npm run build` static files behind the same reverse proxy (HTTPS) |

## Key design decisions

| Decision | Reason |
|---|---|
| Keep the starter stack and auth | Brief requires reuse; it already provides JWT, refresh tokens, BCrypt, email verification and audit logging. |
| Set-based SQL for analytics | Aggregations over ~27k rows × 6 MAT years × 12 months run in tens of milliseconds without an OLAP layer. |
| One published batch at a time, previous batches kept | Gives a stable "single version of truth" and an audit trail of what was shown when. |
| Generic maker-checker with handlers | Same approval, signature and history rules for imports and all master data; new request types only need a handler. |
| AI behind a gateway with a demo mode | Works without credentials, never sends data unless an administrator records approval, provider can be swapped by configuration. |
