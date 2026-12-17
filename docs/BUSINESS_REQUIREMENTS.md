# Business Requirements Document (BRD)

**Client:** Strides Pharma · **Implementation partner:** Technoboost
**Product:** Strides Market Intelligence Platform (IMS) · **Version:** 1.0 (draft for client review) · **Date:** 16 Dec 2026

> Legend — **[C]** confirmed: derived directly from the workbook `IQVIA_MAT Mar26.xlsx`. **[P]** proposed enhancement: recommended by Technoboost, not evidenced in the workbook; needs client sign-off.

---

## 1. Background

Strides Pharma's US generics business tracks its competitive position using an IQVIA National Sales Perspectives (NSP) extract, delivered as a single Excel worksheet (`Mar'26 Dump Data`, 27,378 rows × 73 columns). Today the analysis is done by hand in Excel: filtering by product family, pivoting by corporation and channel, and comparing moving annual totals (MAT) year over year.

Problems with the current process (inferred from the workbook structure):

| # | Problem | Evidence |
|---|---------|----------|
| 1 | A single 7.5 MB flat file holds master data and transaction data together; every attribute is repeated on every row. | 157 corporations, 2,964 NDCs and 875 products repeated across 27,378 rows. **[C]** |
| 2 | Helper formulas are fragile. | Column BU `Mapping = Combined Molecule & Form` is present on 26,787 rows but blank on the last 591 rows (Potassium Citrate, Testosterone): the formula was not filled down. **[C]** |
| 3 | No validation, approval or audit of the data that leadership decisions rely on. | No data validation, protection or change history in the workbook. **[C]** |
| 4 | Key views (share, rank, growth, price erosion) must be rebuilt manually each refresh. | No pivots or summaries in the file; it is a "dump". **[C]** |
| 5 | Monthly refresh replaces the whole file with no reconciliation. | Sheet named for the period ("Mar'26"). **[C]** |

## 2. Business objectives

| ID | Objective | Type |
|----|-----------|------|
| BO-1 | Give leadership a single, trusted view of Strides' US market position across its 61 tracked product families. | [C] |
| BO-2 | Show market size, Strides sales, market share, rank and growth for every product family, channel and competitor, over six MAT years and the latest 12 months. | [C] |
| BO-3 | Replace manual Excel refreshes with a controlled import: validation, reconciliation to source totals, maker-checker approval, and full audit trail. | [P] (process control around the confirmed data) |
| BO-4 | Surface opportunities and risks automatically: share loss, price erosion, new competitor entry, discontinued SKUs, channel gaps. | [P] |
| BO-5 | Provide an AI assistant that answers business questions from authorised data, with source references and human review of recommendations. | [P] (requested in brief) |
| BO-6 | Keep master data (molecules, product families, corporations, SKUs) clean and governed. | [P] |

## 3. Scope

### In scope
1. Import of the IQVIA MAT extract (current and future monthly refreshes with the same layout).
2. Normalised storage of master data and market facts (annual MAT and monthly values).
3. Executive and operational dashboards, portfolio, competitor, channel and SKU analytics.
4. Master data management with maker-checker approval.
5. Data quality monitoring, anomaly detection, lifecycle classification and statistical forecasts.
6. Reports with Excel export.
7. AI assistant and AI insights (live provider or clearly labelled demonstration mode).
8. Users, roles, notifications, audit trail and settings.

### Out of scope (this release)
* Strides internal sales, pricing, inventory, supply or ERP data — **not present in the workbook** (gap G-1).
* Targets/budgets — not present (gap G-2). A placeholder for targets is proposed but not built.
* Formal computer system validation (CSV/CSA). The platform is designed with GxP-relevant controls but **is not claimed to be validated or compliant** (see `SECURITY_AND_COMPLIANCE.md`).

## 4. Stakeholders and user roles

| Role | Who | Key needs |
|------|-----|-----------|
| Executive (`ROLE_EXECUTIVE`) | BU head, Portfolio leadership | Headline KPIs, share and rank, risks, AI executive summary. Read-only. |
| Analyst (`ROLE_ANALYST`) | Market intelligence / business analysts | Explore all data, build reports, export, use the AI assistant, review AI insights. |
| Data Steward (`ROLE_DATA_STEWARD`) | MI data owner | Upload monthly extract, fix data issues, propose master data changes (maker). |
| Approver (`ROLE_APPROVER`) | MI lead / QA | Approve or reject imports and master data changes (checker) with electronic signature. |
| Administrator (`ROLE_ADMIN`) | IT / Technoboost | Users, roles, data scopes, settings, AI configuration, audit. |
| Viewer (`ROLE_USER`) | General business users | Dashboards and reports within their data scope. |

Maker and checker must be different people (enforced).

## 5. Business processes (reverse-engineered)

### BP-1 Monthly market data refresh [C → P]
IQVIA delivers the NSP extract each month (file is named for the period, MAT "Mar'26"). The data steward uploads it; the system parses, validates, reconciles row counts and totals to the source, and shows a data quality report. The steward submits it for approval; an approver signs off; the batch is **published** and becomes the current dataset. Earlier batches stay for history.

### BP-2 Portfolio performance review [C]
For each Strides product family (`Product Mapping`), compare Strides sales against the total market and against competitors over MAT 2021–2026 and the 12 most recent months. Key measures: market size, Strides sales, share, rank, YoY growth, units, price per unit.

### BP-3 Competitive landscape review [C]
Per product family and molecule, rank corporations by MAT sales, identify new entrants (sales only in latest MAT), exits (sales in MAT 2025 but not 2026) and share movement.

### BP-4 Channel strategy [C]
Analyse sales by super channel (Retail, Non-Retail, Mail) and channel (13), and Strides' penetration in each.

### BP-5 Master data governance [P]
Product families, molecules, corporations, manufacturers and SKUs are managed in the application. Changes go through maker-checker approval and are kept in record history.

### BP-6 Insight generation and review [P]
The rule engine and AI produce observations, risks and recommended actions. Analysts or approvers accept or dismiss each one; the AI never changes data or approves records.

## 6. Key performance indicators [C — calculated from workbook measures]

| KPI | Definition |
|-----|-----------|
| Market size (MAT) | Σ Sales $ for the selected MAT year and filter |
| Strides sales | Σ Sales $ where Corporation = `STRIDES PH CORP` |
| Strides market share | Strides sales ÷ market size |
| Share change (pp) | Share(MAT N) − Share(MAT N−1) |
| Strides rank | Rank of Strides among corporations by Sales $ within the product family |
| YoY growth % | (MAT N − MAT N−1) ÷ MAT N−1 |
| CAGR (5 yr) | (MAT 2026 ÷ MAT 2021)^(1/5) − 1 |
| Volume (units) | Σ NSP Ext. Units |
| Price per unit | Sales $ ÷ NSP Ext. Units; price erosion = YoY change |
| Number of competitors | Distinct corporations with Sales $ > 0 |
| Opportunity score [P] | Weighted score from market size, growth, Strides share gap and competitor count (see FRD) |
| Data quality score [P] | 100 − weighted penalty for errors and warnings per 1,000 rows |

Baseline values (MAT Mar 2026, from the workbook): total market **$2.69 B**; Strides **$323.5 M** (rank **#1** of 157 corporations in this basket); Strides present in 58 of 61 product families and ranked #1 in 18; market Sales $ down from $4.01 B (MAT 2021) while units rose from 33.1 B to 45.1 B — strong evidence of generic price erosion.

## 7. Business rules (confirmed from data)

| ID | Rule |
|----|------|
| BR-1 | Each row is unique on **Product Mapping + NDC + Pack + Channel** (0 duplicates). NDC + Channel alone repeats 319 times because one NDC can be reported under several pack configurations. |
| BR-2 | Each Channel belongs to exactly one Super Channel (Retail: Chain Stores, Food Stores, Independent; Mail: Mail; Non-Retail: 9 channels). |
| BR-3 | Each Manufacturer belongs to exactly one Corporation. |
| BR-4 | Each NDC belongs to exactly one Product, Manufacturer and Product Mapping. |
| BR-5 | `Mapping` = `Combined Molecule` ‖ `Form (TLC3)` (formula `=B&D`). |
| BR-6 | Σ monthly Sales $ (Apr 2025–Mar 2026) = MAT Mar 2026 Sales $ on every row (verified: 0 differences). The same holds for units except 3 rows (rounding). |
| BR-7 | All measures are non-negative; blanks mean "no sales" (no zeros are stored). |
| BR-8 | `Rx Status` is always `Rx`. |
| BR-9 | `Product` follows the pattern `<NAME> <MM>/<YYYY> <LABELER>` — launch month and labeler code can be derived. |
| BR-10 | `NDC` = 11-digit NDC code + space + pack description. In 1.3 % of rows the pack text in the NDC column differs from `Pack` (flagged as a warning, not an error). |
| BR-11 | A product family can contain more than one dosage form (Doxycycline Hyclate Tabs, PEG Nuly, Potassium Citrate). |

## 8. Requirement gaps and assumptions

| ID | Gap / assumption | Handling |
|----|------------------|----------|
| G-1 | No Strides internal data (ex-factory sales, price, cost, inventory). | Out of scope; integration point reserved. |
| G-2 | No targets or budgets. | Proposed `targets` module for a later phase. |
| G-3 | No approval process exists in the workbook. | Maker-checker workflow proposed [P]. |
| G-4 | The meaning of `Product Mapping` is inferred as "Strides product family". | Confirm with client. Strides has sales in 58 of 61; 3 families (Doxycycline Hyclate Tabs, Sertraline OS, Sumatriptan AI) appear to be pipeline or watch-list products. |
| G-5 | Strides corporation is identified as `STRIDES PH CORP` (manufacturers `STRIDES PHARMA`, `VENSUN PHARM INC.`). | Configurable "client corporation" flag in master data. |
| G-6 | Units/eaches ratio matches pack quantity on only ~61 % of rows. | Treated as an IQVIA convention; reported as information only. |
| G-7 | Therapeutic area is not in the workbook. | Optional master data field, blank by default. |
| A-1 | Values are USD at IQVIA NSP (invoice) prices, not net of rebates. | Shown in labels and AI answers. |
| A-2 | MAT years are labelled by their end month (MAT Mar 2026 = Apr 2025–Mar 2026). | Applied in all calculations. |
| A-3 | Client data must not be sent to external AI providers without authorisation. | External sharing is **off by default**; an administrator must enable it. |
