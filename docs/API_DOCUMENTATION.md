# API Documentation

REST API of Strides Market Intelligence. Base URL `/api/v1`. All endpoints except `/auth/*` require `Authorization: Bearer <access token>`.

Generated from the running backend's OpenAPI document (`GET /v3/api-docs`, interactive UI at `/swagger-ui.html` in the dev profile; both are disabled in production by default).

## Conventions

- Every response is wrapped: `{ success, message, data, timestamp }`. Lists use `data = { content, page, size, totalElements, totalPages, last }`.
- Paging: `page` (0-based), `size` (max 200), `sort`, `dir` (`asc`/`desc`), `q` (free-text search).
- Market filters (analytics, records, reports, AI): `year`, `family` (repeatable), `corporation`, `channel`, `superChannel`, `form`, `marketType`, `molecule`.
- Errors: 400 validation (field messages in `data`), 401 not signed in, 403 role or segregation-of-duties violation, 404, 409 conflict (version clash, record in use, duplicate), 413 upload too large.
- Excel downloads return `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`.
- Every state change is recorded in record history (`/history`) and every call in the API access log (`/admin/audit-logs`).

## Roles

| Role | Code | Typical rights |
|---|---|---|
| Viewer | ROLE_USER | Dashboards, reports, AI assistant (read) |
| Executive | ROLE_EXECUTIVE | Viewer rights, executive reports |
| Market analyst | ROLE_ANALYST | Record explorer, insight review, regenerate insights |
| Data steward | ROLE_DATA_STEWARD | Upload workbooks, request master data changes |
| Approver (QA) | ROLE_APPROVER | Sign approvals (cannot approve own requests), governance reports |
| Administrator | ROLE_ADMIN | Users, roles, data scope, settings, audit log |

## Endpoints

### AI

Read-only assistant and reviewable insights (LIVE or clearly labelled DEMO mode)

| Method | Path | Purpose | Query parameters | Body |
|---|---|---|---|---|
| POST | `/api/v1/ai/ask` | Ask a question about the published data; returns data, sources and a separate interpretation |  | JSON/multipart |
| GET | `/api/v1/ai/history` |  | all?, page?, size? |  |
| GET | `/api/v1/ai/insights` |  | status?, category?, page?, size? |  |
| POST | `/api/v1/ai/insights/regenerate` |  |  |  |
| POST | `/api/v1/ai/insights/{id}/review` | Accept or dismiss an insight (human review) |  | JSON/multipart |
| GET | `/api/v1/ai/status` | AI mode (LIVE/DEMO), provider and reason |  |  |

### Analytics

Dashboards, portfolio, competitors, channels and market intelligence

| Method | Path | Purpose | Query parameters | Body |
|---|---|---|---|---|
| GET | `/api/v1/analytics/breakdown/{dim}` | Breakdown by a dimension: FAMILY, CORPORATION, MANUFACTURER, CHANNEL, SUPER_CHANNEL, FORM, MOLECULE, MARKET_TYPE | f |  |
| GET | `/api/v1/analytics/channels` |  | f |  |
| GET | `/api/v1/analytics/corporations` |  | f |  |
| GET | `/api/v1/analytics/corporations/{id}` |  | f |  |
| GET | `/api/v1/analytics/dashboard` | Executive dashboard (KPIs, trends, top families, competitors, channels) | f |  |
| GET | `/api/v1/analytics/data-quality` |  |  |  |
| GET | `/api/v1/analytics/filters` | Filter options and dataset information |  |  |
| GET | `/api/v1/analytics/intelligence/anomalies` |  | f, limit? |  |
| GET | `/api/v1/analytics/intelligence/calendar` | 4-4-5 calendar pattern detected in the monthly data | f |  |
| GET | `/api/v1/analytics/intelligence/forecast` |  | f, clientOnly?, horizon? |  |
| GET | `/api/v1/analytics/intelligence/risks` |  | f |  |
| GET | `/api/v1/analytics/kpis` |  | f |  |
| GET | `/api/v1/analytics/lifecycle` |  | f |  |
| GET | `/api/v1/analytics/portfolio` |  | f |  |
| GET | `/api/v1/analytics/portfolio/{familyId}` |  | f |  |
| GET | `/api/v1/analytics/trend/annual` |  | f |  |
| GET | `/api/v1/analytics/trend/monthly` |  | f |  |

### Approvals

Maker-checker requests and e-signature decisions

| Method | Path | Purpose | Query parameters | Body |
|---|---|---|---|---|
| GET | `/api/v1/approvals` | List requests; non-approvers only see their own | status?, type?, mine?, q?, page?, size? |  |
| GET | `/api/v1/approvals/pending-count` |  |  |  |
| GET | `/api/v1/approvals/{id}` |  |  |  |
| POST | `/api/v1/approvals/{id}/cancel` |  |  |  |
| POST | `/api/v1/approvals/{id}/decision` | Approve or reject with electronic signature (password re-entry). The requester cannot decide. |  | JSON/multipart |

### Imports

Excel upload, validation, reconciliation and publication

| Method | Path | Purpose | Query parameters | Body |
|---|---|---|---|---|
| GET | `/api/v1/imports` |  | status?, q?, page?, size? |  |
| POST | `/api/v1/imports` | Upload an IQVIA .xlsx extract; validation runs in the background |  | JSON/multipart |
| PATCH | `/api/v1/imports/issues/{issueId}` |  |  | JSON/multipart |
| GET | `/api/v1/imports/{id}` |  |  |  |
| GET | `/api/v1/imports/{id}/file` | Download the original uploaded file (read-only copy) |  |  |
| GET | `/api/v1/imports/{id}/issues` |  | severity?, rule?, q?, page?, size? |  |
| POST | `/api/v1/imports/{id}/submit` | Submit a validated batch for publication approval (maker) |  | JSON/multipart |

### Master data

Families, molecules, corporations, manufacturers, channels, forms, products and SKUs

| Method | Path | Purpose | Query parameters | Body |
|---|---|---|---|---|
| GET | `/api/v1/master-data` | Master data types with field metadata and counts |  |  |
| GET | `/api/v1/master-data/{type}` |  | q?, active?, page?, size?, sort?, dir?, all |  |
| POST | `/api/v1/master-data/{type}` | Request a new record (goes to an approver) |  | JSON/multipart |
| POST | `/api/v1/master-data/{type}/bulk` | Bulk upload from the exported template; dryRun=true validates only | dryRun?, justification? | JSON/multipart |
| GET | `/api/v1/master-data/{type}/export` |  | q?, active? |  |
| GET | `/api/v1/master-data/{type}/options` |  | q?, limit? |  |
| DELETE | `/api/v1/master-data/{type}/{id}` | Request a soft delete (only for records not used by the published dataset) |  | JSON/multipart |
| GET | `/api/v1/master-data/{type}/{id}` |  |  |  |
| PUT | `/api/v1/master-data/{type}/{id}` | Request a change (goes to an approver); send the version you loaded |  | JSON/multipart |

### Record explorer

Row-level IQVIA records (transactions)

| Method | Path | Purpose | Query parameters | Body |
|---|---|---|---|---|
| GET | `/api/v1/records` |  | f, q?, lifecycle?, dq?, manufacturer?, clientOnly?, minSales?, page?, size?, sort?, dir? |  |
| GET | `/api/v1/records/columns` |  |  |  |
| GET | `/api/v1/records/export` |  | f, q?, lifecycle?, dq?, manufacturer?, clientOnly?, minSales? |  |
| GET | `/api/v1/records/{id}` |  |  |  |

### Reports

Standard reports with on-screen preview and Excel export

| Method | Path | Purpose | Query parameters | Body |
|---|---|---|---|---|
| GET | `/api/v1/reports` |  |  |  |
| GET | `/api/v1/reports/{id}` |  | f, limit? |  |
| GET | `/api/v1/reports/{id}/export` |  | f |  |

### System

Notifications, settings, record history and global search

| Method | Path | Purpose | Query parameters | Body |
|---|---|---|---|---|
| GET | `/api/v1/history` |  | entityType?, user?, q?, page?, size? |  |
| GET | `/api/v1/history/{entityType}/{entityId}` |  |  |  |
| GET | `/api/v1/notifications` |  | limit? |  |
| POST | `/api/v1/notifications/read-all` |  |  |  |
| POST | `/api/v1/notifications/{id}/read` |  |  |  |
| GET | `/api/v1/search` |  | q |  |
| GET | `/api/v1/settings` |  |  |  |
| PUT | `/api/v1/settings/{key}` |  |  | JSON/multipart |

### Users and roles

User creation, role assignment and row-level data scope (admin)

| Method | Path | Purpose | Query parameters | Body |
|---|---|---|---|---|
| GET | `/api/v1/admin/access/roles` |  |  |  |
| POST | `/api/v1/admin/access/users` | Create a user with a role (active, email verified by the administrator) |  | JSON/multipart |
| PATCH | `/api/v1/admin/access/users/{id}/role` |  |  | JSON/multipart |
| GET | `/api/v1/admin/access/users/{id}/scope` |  |  |  |
| PUT | `/api/v1/admin/access/users/{id}/scope` | Restrict a user to product families (empty list = unrestricted) |  | JSON/multipart |

### admin-user-controller

| Method | Path | Purpose | Query parameters | Body |
|---|---|---|---|---|
| GET | `/api/v1/admin/users` |  | pageable |  |
| PATCH | `/api/v1/admin/users/{userId}/status` |  |  | JSON/multipart |

### audit-log-controller

| Method | Path | Purpose | Query parameters | Body |
|---|---|---|---|---|
| GET | `/api/v1/admin/audit-logs` |  | from, to, pageable |  |
| GET | `/api/v1/admin/audit-logs/users/{userId}` |  | from, to, action?, pageable |  |
| GET | `/api/v1/admin/audit-logs/users/{userId}/last-week` |  | pageable |  |
| GET | `/api/v1/admin/audit-logs/users/{userId}/today` |  | pageable |  |

### auth-controller

| Method | Path | Purpose | Query parameters | Body |
|---|---|---|---|---|
| POST | `/api/v1/auth/login` |  |  | JSON/multipart |
| POST | `/api/v1/auth/logout` |  |  |  |
| POST | `/api/v1/auth/refresh-token` |  |  | JSON/multipart |
| POST | `/api/v1/auth/register` |  |  | JSON/multipart |
| POST | `/api/v1/auth/resend-verification` |  | email |  |
| GET | `/api/v1/auth/verify-email` |  | token |  |

### user-controller

| Method | Path | Purpose | Query parameters | Body |
|---|---|---|---|---|
| GET | `/api/v1/users/me` |  |  |  |
