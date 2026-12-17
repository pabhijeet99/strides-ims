# Testing Report

Test date: 16 December 2026. Environment: Windows 11 PC, portable JDK 25 and PostgreSQL 17.12, backend on :8080 (profile `dev`), frontend Vite dev server on :5173, Chromium-based browser pane. Dataset: `IQVIA_MAT Mar26.xlsx` (sheet "Mar 26 Dump Data", 27,378 rows × 73 columns).

This is developer testing. It is **not** a formal validation (no approved test protocol, no independent tester, no IQ/OQ/PQ).

## 1. Excel import and reconciliation

| Check | Result |
|---|---|
| Rows read / loaded / rejected | 27,378 / 27,378 / 0 |
| Rows with warnings (loaded, flagged) | 372 |
| Data quality score | 99.66 |
| Processing time (validate + load + reconcile) | 17.0 s |
| Reconciliation status | **MATCHED** for all 6 MAT years and all 12 months (sales and units) |
| Independent cross-check | MAT totals computed separately from the workbook during analysis (EXCEL_MAPPING.md, "Baseline") equal the database totals |

| Period | Sales in workbook (US$) | Sales in database (US$) | Units in workbook | Units in database |
|---|---:|---:|---:|---:|
| MAT 2021 | 4,011,855,554 | 4,011,855,554 | 33,084,493,450 | 33,084,493,450 |
| MAT 2022 | 3,356,801,581 | 3,356,801,581 | 37,028,368,523 | 37,028,368,523 |
| MAT 2023 | 3,097,717,718 | 3,097,717,718 | 44,253,652,605 | 44,253,652,605 |
| MAT 2024 | 3,041,755,635 | 3,041,755,635 | 45,337,484,681 | 45,337,484,681 |
| MAT 2025 | 3,038,144,906 | 3,038,144,906 | 45,945,803,796 | 45,945,803,796 |
| MAT 2026 | 2,686,546,942 | 2,686,546,942 | 45,135,332,644 | 45,135,332,644 |
| Apr 2025 – Mar 2026 (12 months) | each month matched | | | |

Issues found during import testing and how they were resolved:

| Finding | Resolution |
|---|---|
| 73 NDCs with an "R" prefix and 5 with a "P" prefix were rejected as invalid NDCs | They are IQVIA proprietary codes (relabeler / pseudo-NDC). Accepted, flagged INFO `NDC_RELABELER`; column widened to 12 characters (migration V4). |
| 13 rows of manufacturer "STRIDES PHARMA" sit under another corporation | Downgraded from error to WARNING `MANUFACTURER_CORP`; rows keep the corporation given in the source. Needs business confirmation (see IMPLEMENTATION_STATUS.md). |

## 2. Headline figures (spot checks against the workbook)

| Figure | Application | Expected |
|---|---|---|
| Market MAT Mar 2026 | $2.69B (2,686,546,942) | Workbook sum |
| Strides (STRIDES PH CORP) MAT Mar 2026 | $323.5M, −0.7% vs prior | Workbook sum |
| Strides value share | 12.04%, +1.3 pp | 323.51 / 2,686.55 |
| Strides rank | #1 of 130 corporations with sales | Workbook ranking |
| 4-4-5 calendar | Quarter-end months ≈ 24% above other months (ratio 1.243) | Jun, Sep, Dec, Mar have five weeks |

## 3. API end-to-end tests

Scripts in `tests/api/` (Python standard library; run against a started backend). Results of the final run:

**`test_rbac_maker_checker.py`: 17 / 17 passed**

- Viewer blocked from settings (403) and record explorer (403); cannot request a master change (403); can read dashboards (200)
- Steward's create request is not applied before approval
- Maker cannot approve own request (403); wrong signature password refused (400); approver signs and the change is applied
- Update request; reject without reason refused (400); reject with reason does not apply the change; history recorded
- Deleting a family used by published data refused (409); duplicate name refused (400)

**`test_exports_scope.py`: 10 / 10 passed**

- Excel exports for portfolio, SKUs and records are valid .xlsx files
- Analyst cannot open the audit-history report; approver sees change history and approval log
- Viewer restricted to the ACARBOSE family sees one family, KPIs of $8,334,438 only, and the AI assistant answers within that scope; scope reset afterwards

**Smoke test (all roles' main endpoints)**: every analytics, report, master data, settings, approvals, notifications, AI and search endpoint returned 200 for the administrator.

**AI assistant (DEMO mode)**: overview (13 facts), competitor (11), risk (5) and forecast (17) questions answered with cited sources; an instruction to approve a request was refused (ACTION_REQUEST). 38 insights generated; viewer cannot review insights (403); analyst can accept.

**Security behaviour observed**: repeated sign-ins from the test scripts triggered the auth rate limit (HTTP 429) as designed.

## 4. Browser verification (UI)

Every screen was opened as administrator with no console errors: executive dashboard, portfolio, family detail, competitors, channels, market intelligence, AI assistant, AI insights, record explorer (with record drawer), master data (list, record drawer with history, edit form), Excel imports (batch detail with reconciliation tab), data quality, reports (catalogue and preview), approvals, audit trail, users and access, settings. Light and dark mode both checked.

End-to-end in the browser: the data steward edited a dosage form description and submitted it with a justification (request #5, change not applied); the approver opened the request, saw the field-level diff, rejected it with password and reason; status, signature meaning and history updated.

UI defects found and fixed during testing: share values rounded to whole percent, chart animations not rendering in background tabs, modal opening behind the record drawer, missing layout classes on the reports and login pages, numeric cells wrapping.

## 5. Build

| Item | Result |
|---|---|
| Backend compile (`./mvnw spring-boot:run`) | OK |
| Frontend production build (`npm run build`) | OK; bundles: app 309 kB, charts 430 kB, vendor 94 kB (gzip 92 / 115 / 34 kB) |

## 6. Not tested / limitations

- The starter's JUnit context test uses Testcontainers, which needs Docker; Docker is not installed on this PC, so `./mvnw test` was not run. No new JUnit tests were added; the API scripts above cover the behaviour.
- No load test beyond the real dataset; no penetration test; no accessibility audit with assistive technology (keyboard focus, labels and table views were built in).
- LIVE AI mode was not exercised because no provider key is configured; the provider code compiles against the official SDKs and falls back to DEMO on error.
- Uploading a second workbook through the UI and publishing it over the current dataset (supersede flow) has not been run end to end; the first dataset was loaded by the start-up bootstrap.
- Mobile layout checked only by CSS breakpoints, not on devices.
