# Implementation Status

Status at 16 December 2026, branch `feature/strides-market-intelligence`. Legend: ✅ done and verified · 🟡 partly done · ⏳ not started / proposed.

## Brief checklist

| # | Item | Status | Notes |
|---|---|---|---|
| 1 | Inspect folder and starter pack, reuse stack | ✅ | Spring Boot 4.1 / Java 25, React 19 / Vite; starter auth, users and audit kept; starter pages kept (old dashboard preserved as **My profile**) |
| 2 | Analyse every worksheet | ✅ | One sheet, 27,378 × 73; see DATA_DICTIONARY.md, EXCEL_MAPPING.md |
| 3 | Documentation set (15 documents) | ✅ | docs/; confirmed [C] vs proposed [P] marked in the requirements |
| 4 | Normalised database with migrations | ✅ | Flyway V1–V4, 28 tables |
| 5 | Automated, validated, reconciled Excel import | ✅ | 27,378 / 27,378 rows; all periods MATCHED |
| 6 | Executive and operational dashboards | ✅ | Dashboard, portfolio, competitors, channels, intelligence, data quality |
| 7 | Master data | ✅ | 11 entity types, metadata-driven forms, bulk upload, export, history |
| 8 | Transactions | ✅ | Record explorer over the IQVIA rows (read-only by design: the source of truth is the IQVIA file; corrections go through a new import) |
| 9 | Maker-checker workflow and approvals | ✅ | Imports and all master data; e-signature; segregation of duties |
| 10 | Reports and analytics | ✅ | 9 reports, preview, Excel export, print |
| 11 | Excel import and export | ✅ | Upload, bulk master upload, exports on every list |
| 12 | Notifications | ✅ | In-app, role-targeted, read/unread; e-mail not wired (starter mail service exists) |
| 13 | Users and roles | ✅ | 6 roles, row-level data scope, activation |
| 14 | Audit trail | ✅ | Record history + API access log |
| 15 | Settings | ✅ | Typed settings with audit |
| 16 | AI assistant and insights | ✅ | Anthropic / OpenAI / Azure OpenAI, keys in env, demo mode, sources, human review |
| 17 | Common features (CRUD, search, filters, sort, paging, validation, bulk, details, status, history, RBAC) | 🟡 | All present on master data. Imports, approvals, insights and users are workflow objects, so they have create/act but not free edit/delete by design |
| 18 | Premium UI (sidebar, breadcrumbs, search, KPI cards, grids, drill-down charts, modals, skeletons, empty states, toasts, light/dark) | ✅ | |
| 19 | REST API with service layers, docs | ✅ | 77 operations, OpenAPI at `/v3/api-docs` |
| 20 | Tests | 🟡 | API end-to-end scripts (27 checks pass) and browser verification; no JUnit added (Testcontainers needs Docker) |
| 21 | Reconcile against Excel | ✅ | TESTING_REPORT.md §1 |
| 22 | Run locally and verify | ✅ | Running on this PC: API :8080, UI :5173 |
| 23 | Compliance treated as considerations only | ✅ | SECURITY_AND_COMPLIANCE.md makes no compliance claim |

## Decisions taken without asking (reversible)

| Decision | Why |
|---|---|
| Portable JDK and PostgreSQL on drive D | Installer needed admin rights; drive C is nearly full |
| Self-registered accounts start inactive | Confidential data: an administrator should approve every account |
| CORS limited to configured origins | Starter allowed any origin with credentials |
| SQL parameter logging switched off in dev | It wrote password hashes and client data to the log |
| IQVIA letter-prefixed NDCs accepted as INFO | They are IQVIA codes, not errors |
| "STRIDES PHARMA" rows under another corporation loaded with a WARNING | Keeps source totals reconciled; needs confirmation (below) |
| AI defaults to demonstration mode | Brief forbids sending client data externally without authorisation |
| Anthropic default model `claude-opus-5-5` with server-side refusal fallbacks | Current Anthropic model; fallbacks keep answers available if a request is declined |

## Open questions for Strides / Technoboost

1. Is "Product Mapping" the list of Strides product families (58 with sales, 3 without)? (BRD G-4)
2. Should the 13 "STRIDES PHARMA" rows reported under another corporation count as Strides? (data quality rule MANUFACTURER_CORP)
3. Approval policy: is one approver enough for publishing a dataset, or are two signatures required?
4. Is sending aggregated figures to an external AI provider acceptable, and which provider (Azure OpenAI in the Strides tenant is the most contained option)?
5. Which identity provider should be used for single sign-on?
6. Targets/budgets and Strides internal sales data: in scope for a later phase? (BRD G-1, G-2)

## Proposed next steps

| Priority | Item |
|---|---|
| High | Answer the open questions; SSO with MFA; production hosting with backups and TLS |
| High | JUnit/Testcontainers tests in CI (needs Docker); OWASP dependency scan |
| Medium | E-mail notifications using the starter mail service; scheduled monthly import reminder |
| Medium | Targets and budget module; Strides internal sales integration |
| Medium | Live AI pilot with an evaluation set built from accepted insights |
| Low | Saved views and report scheduling; PDF export; mobile polishing |
