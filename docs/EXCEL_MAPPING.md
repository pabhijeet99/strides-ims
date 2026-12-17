# Excel-to-Application Mapping

Workbook: `IQVIA_MAT Mar26.xlsx` → one worksheet, `Mar'26 Dump Data`. Every column is accounted for below; none is silently ignored.

## 1. Worksheet inventory

| Worksheet | State | Rows × Cols | Formulas | Validations / pivots / tables | Role in the business | Application module |
|-----------|-------|------------|----------|------------------------------|----------------------|--------------------|
| `Mar'26 Dump Data` | Visible | 27,378 × 73 (A1:BU27379) | 26,787 cells in column BU (`=B&D`); calc chain present | None. Auto-filter on A1:BS27379 | Master + transactional market data for the Strides US generics portfolio | Data Import, Market Explorer, all dashboards and analytics |

No other worksheets, hidden sheets, named ranges (other than the hidden `_FilterDatabase`), pivot tables, charts or external links exist in the file.

## 2. Column → table → screen → rule → report

| Excel column(s) | Database | Screen(s) | Business rules / validation | Reports & KPIs |
|-----------------|----------|-----------|-----------------------------|----------------|
| A Product Mapping | `md_product_family` | Portfolio, Product family detail, Master data › Product families, global filter | Required (ERR `REQ_FAMILY`) | Portfolio performance, share by family |
| B Combined Molecule | `md_molecule` | Master data › Molecules, Market Explorer filter | Required; `!` ⇒ combination | Molecule market summary |
| C Combined Salt | `md_salt` | SKU detail, Master data › Salts (within Molecules) | Required; must contain molecule components (WARN `SALT_MOLECULE`) | — |
| D Form (TLC3) | `lkp_dosage_form` | Form mix chart, filter | Required; first token is 3-letter code (WARN `FORM_CODE`) | Form mix |
| E Super Channel | `lkp_super_channel` | Channel analytics, filter | Required; one of RETAIL / NON-RETAIL / MAIL | Channel performance |
| F Channel | `lkp_channel` | Channel analytics, filter | Required; must always map to the same super channel (ERR `CHANNEL_HIERARCHY`) | Channel performance |
| G Corporation | `md_corporation` (`is_client` for Strides) | Competitors, Competitor detail, filter | Required | Competitor landscape, rank, share |
| H Manufacturer | `md_manufacturer` | Competitor detail, SKU detail | Required; one corporation per manufacturer (ERR `MANUFACTURER_CORP`) | — |
| I Strength | `md_sku.strength` | SKU detail, Market Explorer | Optional; blank ⇒ WARN `MISSING_STRENGTH` (32 rows, PEG kits) | — |
| J Pack Size, K Pack Quantity | `md_sku` | SKU detail | Required numeric > 0 (ERR `PACK_NUMERIC`) | Price per unit |
| L Pack | `md_sku.pack_desc` | SKU detail, Market Explorer | Required | — |
| M Product Sum | `md_product_group` | Brand view, filter | Required | Brand vs generic |
| N Product | `md_product` (+ launch month, labeler) | SKU detail, New launches | Required; pattern `NAME MM/YYYY LABELER` (WARN `PRODUCT_PATTERN`) | New launch tracker |
| O Brand/Generic | `md_product.market_type`, `mkt_record.market_type` | Filter, brand/generic split | One of BRAND / GENERIC / BRANDED GENERIC (ERR `MARKET_TYPE`) | Brand vs generic mix |
| P Rx Status | `md_sku.rx_status` | SKU detail | Required | — |
| Q NDC | `md_sku.ndc_code`, `ndc_label` | Market Explorer search, SKU detail | Required; 11 digits (ERR `NDC_FORMAT`); pack text should equal Pack (WARN `NDC_PACK_MISMATCH`, 358 rows) | SKU list |
| R–AI MAT 2021–2026 Sales $, Units, Eaches | `mkt_annual_value` | All dashboards, trends, family/competitor detail | Numeric ≥ 0 (ERR `NEGATIVE_VALUE`); blank = no sales | Market size, share, growth, CAGR, price/unit |
| AJ–BS Apr 2025–Mar 2026 monthly | `mkt_monthly_value` | Monthly trend, anomalies, forecast | Numeric ≥ 0; Σ12 months = MAT 2026 (WARN `MAT_MONTHLY_RECON`, tolerance $1) | Monthly trend, anomaly report, forecast |
| BT (blank) | — | — | Must be blank (INFO `BLANK_COLUMN`) | — |
| BU Mapping | `mkt_record.mapping_key`, `mapping_derived` | Record detail | Must equal B‖D (ERR `MAPPING_MISMATCH`); blank ⇒ recomputed, INFO `MAPPING_DERIVED` (591 rows) | Data quality report |

## 3. Uniqueness and relationships reverse-engineered

| Relationship | Finding | Implemented as |
|--------------|---------|----------------|
| Row key | Product Mapping + NDC + Pack + Channel is unique (0 dups); NDC + Channel repeats 319× because pack configurations differ | `md_sku` UNIQUE(ndc_label, pack_desc) + `mkt_record` UNIQUE(batch, sku, channel); duplicates of the full key → ERR `DUPLICATE_KEY` |
| Channel → Super Channel | Strictly 1:N | FK `lkp_channel.super_channel_id` |
| Manufacturer → Corporation | Strictly N:1 | FK |
| NDC → Product / Manufacturer / Family | Strictly N:1 | FKs on `md_sku`, `md_product` |
| Product Mapping → Molecule | N:1; 3 families have 2 forms | FK `md_product_family.molecule_id`; form on SKU |

## 4. Reconciliation performed on every import

1. Row count: source data rows = loaded `mkt_record` rows.
2. Totals per MAT year and per month for Sales $, Units and Eaches: source sum = database sum (tolerance 0.01).
3. Distinct counts: families, corporations, NDCs, channels.
4. Result stored on `imp_batch` (`source_totals`, `loaded_totals`, `reconciliation_status`) and shown on the Import detail screen; a batch with a failed reconciliation cannot be submitted for approval.

Baseline (current workbook) — MAT Sales $: 2021 $4,011.86 M · 2022 $3,356.80 M · 2023 $3,097.72 M · 2024 $3,041.76 M · 2025 $3,038.14 M · 2026 $2,686.55 M.
