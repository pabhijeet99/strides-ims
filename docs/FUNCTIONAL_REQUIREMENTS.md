# Functional Requirements Document (FRD)

Companion to `BUSINESS_REQUIREMENTS.md`. **[C]** = confirmed from workbook, **[P]** = proposed enhancement.

## 1. Global behaviour

| ID | Requirement |
|----|-------------|
| FR-G1 | All screens require authentication (JWT, starter pack). Access per role as in §9. |
| FR-G2 | A global filter bar (MAT year, product family, channel/super channel, brand/generic) applies to analytics screens and is kept in the URL so views can be shared. |
| FR-G3 | Global search (Ctrl/⌘+K) finds product families, molecules, corporations, NDCs and screens. |
| FR-G4 | Every grid supports server-side pagination, sorting, quick search, multi-column filters, column-based Excel export. |
| FR-G5 | Light and dark themes; responsive layout down to 360 px. |
| FR-G6 | All monetary values in USD at IQVIA NSP prices, labelled "MAT Mar YYYY". |
| FR-G7 | Users with a data scope see only their product families everywhere (dashboards, grids, exports, AI). |

## 2. Executive dashboard [C]
FR-E1 KPI cards: market size, Strides sales, Strides share (and pp change), Strides rank, YoY growth, units, price per unit change, families where Strides is #1. Each card drills down to the relevant screen.
FR-E2 Six-year MAT trend: market vs Strides (sales and share).
FR-E3 12-month trend Apr 2025–Mar 2026.
FR-E4 Top product families by market size with Strides share; click → family detail.
FR-E5 Top competitors; click → competitor detail.
FR-E6 Channel mix (super channel → channel drill-down).
FR-E7 AI insights panel: observations, trends, risks, actions, executive summary, each labelled with its origin (rule engine / AI / demo).

## 3. Operational dashboard [P]
FR-O1 Current dataset: file, period, published by/at, record count, DQ score.
FR-O2 Pending approvals, open data issues by severity, recent imports.
FR-O3 Monthly anomalies (z-score > 2.5 or ±50 % month-on-month for families > $100 k).
FR-O4 Lifecycle counts: new, discontinued, growing, declining SKU-channel records.

## 4. Analytics modules [C]
FR-A1 **Portfolio:** table of the 61 product families with market size, Strides sales, share, share change, rank, growth, competitors, opportunity score [P]; detail page with competitor ranking, channel split, form split, SKU list, annual and monthly trends, forecast.
FR-A2 **Competitors:** corporations with sales, growth, share, overlap with Strides families; detail page with their families and head-to-head vs Strides.
FR-A3 **Channels:** super channel and channel sales, growth, Strides penetration.
FR-A4 **Market Explorer:** the full record grid (27,378 rows) with all attributes and selectable measures; record detail drawer showing annual and monthly values, DQ flags, lifecycle and source row number.
FR-A5 **Opportunity score [P]:** 0–100 = 35 % market size percentile + 25 % growth percentile + 25 % share gap (1 − Strides share) + 15 % low competitor intensity. Labelled as a heuristic.

## 5. Excel import and export
FR-I1 Upload `.xlsx` (≤ 50 MB); streaming parser; header validated against the expected 73-column layout (extra or missing columns reported).
FR-I2 Row validation with the rules in `EXCEL_MAPPING.md`; issues stored with row number, field, value and severity.
FR-I3 Reconciliation (row counts and totals per period); DQ score.
FR-I4 Statuses: VALIDATING → VALIDATED / FAILED → PENDING_APPROVAL → PUBLISHED / REJECTED; previous published batch → SUPERSEDED.
FR-I5 Duplicate file detection by SHA-256 (warning).
FR-I6 Download issue report (.xlsx). Export any grid or report (.xlsx). Download the import template (header row).
FR-I7 The original upload is never modified; the stored batch keeps file name, size and hash.

## 6. Master data management [P]
FR-M1 CRUD for product families, molecules, corporations, manufacturers, channels, dosage forms and SKUs with field validation and uniqueness checks.
FR-M2 Data stewards submit changes as approval requests; approvers apply them. Administrators may apply directly; this is recorded.
FR-M3 Soft delete only; records referenced by facts cannot be deleted (deactivate instead).
FR-M4 Every change is written to record history with before/after values; history visible on the record.
FR-M5 Bulk upload/download of master data via Excel.

## 7. Workflow and approvals [P]
FR-W1 Approval inbox with filters by type and status; details show proposed vs current values.
FR-W2 Approve/reject requires a comment for rejection and **re-entry of the approver's password** as an electronic signature with a stated meaning ("Approved"/"Rejected").
FR-W3 The requester cannot approve their own request.
FR-W4 Notifications go to approvers on submission and to the requester on decision.

## 8. AI capabilities [P]
FR-AI1 Assistant (chat panel available on every screen and full page): natural-language questions answered from authorised data with a **Data** section (exact figures with source references: table, filters, period) and a separate **AI interpretation** section.
FR-AI2 Supported intents: market size, share, rank, growth/trend, top competitors, channel mix, anomalies/exceptions, data quality, opportunities, executive summary, KPI explanations, report generation (downloadable).
FR-AI3 Provider configurable (Anthropic, OpenAI, Azure OpenAI) via environment variables. Without credentials the system runs in **Demonstration mode**, clearly badged, using deterministic templated narratives over real query results.
FR-AI4 Client data is sent to an external provider only when an administrator has enabled `ai.external-data-sharing`; otherwise only aggregated facts are used locally (demo) — even when keys exist.
FR-AI5 AI insights (observations, trends, risks, actions, next steps, executive summary) generated after each publish and on demand; each requires human review (Accept/Dismiss) before it is shown as "Reviewed".
FR-AI6 AI cannot create, change, approve or delete any record. Its tools are read-only analytics queries.
FR-AI7 Every AI interaction is logged (question, answer, mode, provider, sources, user, time).
FR-AI8 Data intelligence: anomaly detection, missing-value and duplicate detection, DQ scoring, lifecycle classification, risk identification (share loss, price erosion, competitor entry), 3-month statistical forecast for families with 12 months of history.

## 9. Administration
FR-S1 Users: list, create, activate/deactivate, change role, set data scope.
FR-S2 Audit trail: request log (starter pack) + record history + AI log, filterable, exportable.
FR-S3 Settings: thresholds (anomaly z-score, growth bands), client corporation, AI provider status, external data sharing, session timeout.
FR-S4 Notifications: bell with unread count, mark read, notification page.

## 10. Role permissions

| Capability | Viewer | Executive | Analyst | Data Steward | Approver | Admin |
|-----------|:-:|:-:|:-:|:-:|:-:|:-:|
| Dashboards, analytics, reports | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| Market Explorer & export | – | ✓ | ✓ | ✓ | ✓ | ✓ |
| AI assistant | – | ✓ | ✓ | ✓ | ✓ | ✓ |
| Review AI insights | – | – | ✓ | – | ✓ | ✓ |
| Upload / validate imports | – | – | – | ✓ | – | ✓ |
| Propose master data changes | – | – | – | ✓ | – | ✓ |
| Approve imports & changes | – | – | – | – | ✓ | ✓ |
| Data quality issue handling | – | – | ✓ | ✓ | ✓ | ✓ |
| Users, scopes, settings, audit | – | – | – | – | – | ✓ |
