# Data Dictionary

Source: `IQVIA_MAT Mar26.xlsx`, worksheet `Mar'26 Dump Data` (the only worksheet; no hidden sheets, defined names other than the auto-filter, pivots, tables or data validations). 27,378 data rows, 73 columns (A–BU). Statistics below were profiled on 16 Dec 2026.

## 1. Source columns

| Col | Source column | Type | Nulls | Distinct | Example | Meaning | Target |
|-----|---------------|------|------:|---------:|---------|---------|--------|
| A | Product Mapping | text | 0 | 61 | `HYDRO APAP` | Strides product family the row is tracked under | `md_product_family.name` |
| B | Combined Molecule | text | 0 | 55 | `ACETAMINOPHEN!HYDROCODONE` | Active molecule(s); `!` separates combination components | `md_molecule.name` |
| C | Combined Salt | text | 0 | 62 | `ACARBOSE(BASE)` | Molecule with salt form | `md_salt.name` |
| D | Form (TLC3) | text | 0 | 14 | `ABA TABS UNCOAT REGULAR ORD` | IQVIA 3-letter form code + description | `lkp_dosage_form` (code = first token) |
| E | Super Channel | text | 0 | 3 | `RETAIL` | Retail / Non-Retail / Mail | `lkp_super_channel` |
| F | Channel | text | 0 | 13 | `CHAIN STORES` | Outlet channel | `lkp_channel` |
| G | Corporation | text | 0 | 157 | `STRIDES PH CORP` | Parent company | `md_corporation` |
| H | Manufacturer | text | 0 | 172 | `STRIDES PHARMA` | Labeler / manufacturer | `md_manufacturer` |
| I | Strength | text | 32 | 92 | `100MG`, `15-300MG` | Strength; blank only for PEG powder kits | `md_sku.strength` |
| J | Pack Size | integer | 0 | 12 | `1` | Packs per unit of sale | `md_sku.pack_size` |
| K | Pack Quantity | decimal | 0 | 52 | `100` | Units per pack | `md_sku.pack_quantity` |
| L | Pack | text | 0 | 848 | `TAB 100MG 100` | Pack description | `md_sku.pack_desc` |
| M | Product Sum | text | 0 | 120 | `NORCO` | Brand / product group | `md_product_group.name` |
| N | Product | text | 0 | 875 | `ACARBOSE 10/2013 ALE` | IQVIA product: name, launch MM/YYYY, labeler code | `md_product` (+ parsed `launch_month`, `labeler_code`) |
| O | Brand/Generic | text | 0 | 3 | `GENERIC` | BRAND / GENERIC / BRANDED GENERIC | `md_product.market_type` |
| P | Rx Status | text | 0 | 1 | `Rx` | Prescription status | `md_sku.rx_status` |
| Q | NDC | text | 0 | 2,964 | `47781034201 TAB 100MG 100` | 11-digit NDC + pack text | `md_sku.ndc_code`, `md_sku.ndc_label` |
| R–W | MAT Mar 2021…2026 _Sales $ | decimal | 9,045–10,230 | — | `185` | Moving annual total sales (USD, NSP) ending March of the year | `mkt_annual_value.sales_usd` |
| X–AC | MAT Mar 2021…2026 _NSP Ext. Units | decimal | same | — | `400` | Extended units (tablets/capsules/ml) | `mkt_annual_value.units` |
| AD–AI | MAT Mar 2021…2026 _Eaches | decimal | same | — | `4` | Packs (eaches) | `mkt_annual_value.eaches` |
| AJ–AU | Apr 2025…Mar 2026 _Sales $ | decimal | 14,752–15,361 | — | `11801` | Monthly sales | `mkt_monthly_value.sales_usd` |
| AV–BG | Apr 2025…Mar 2026 _NSP Ext. Units | decimal | same | — | `37200` | Monthly units | `mkt_monthly_value.units` |
| BH–BS | Apr 2025…Mar 2026 _Eaches | decimal | same | — | `372` | Monthly eaches | `mkt_monthly_value.eaches` |
| BT | *(blank, no header)* | — | 27,378 | 0 | — | Spacer column | Ignored (documented) |
| BU | Mapping | formula `=B&D` | 591 | 60 | `ACARBOSEABA TABS UNCOAT REGULAR ORD` | Molecule + form lookup key | `mkt_record.mapping_key`; recomputed when blank (`mapping_derived = true`) |

Every row has at least one non-blank measure. No negative values and no zeros are stored; blank = no sales.

## 2. Derived fields

| Field | Derivation | Table |
|-------|-----------|-------|
| `dosage_form.code` | First token of `Form (TLC3)` (`ABA`) | `lkp_dosage_form` |
| `product.launch_month` | `MM/YYYY` token of `Product` → first day of month | `md_product` |
| `product.labeler_code` | Last token of `Product` | `md_product` |
| `sku.ndc_code` | First 11 characters of `NDC` | `md_sku` |
| `corporation.is_client` | `true` for `STRIDES PH CORP` (configurable) | `md_corporation` |
| `record.lifecycle_status` | NEW (sales only in MAT 2026), DISCONTINUED (MAT 2025 > 0, MAT 2026 blank), GROWING (YoY ≥ +10 %), DECLINING (≤ −10 %), STABLE otherwise | `mkt_record` |
| `record.dq_flags` | Comma list of data quality rule codes hit by the row | `mkt_record` |

## 3. Application tables

Audit columns on every master and workflow table (from the starter's `BaseEntity`): `created_by`, `updated_by`, `created_date`, `last_modified_date`, `is_deleted` (soft delete), `is_active`, `version` (optimistic locking).

### Lookups
| Table | Columns |
|-------|---------|
| `lkp_super_channel` | `id` PK, `name` UNIQUE, `sort_order` |
| `lkp_channel` | `id` PK, `name` UNIQUE, `super_channel_id` FK |
| `lkp_dosage_form` | `id` PK, `code` (3 chars), `name` UNIQUE (full TLC3 label), `description` |

### Master data
| Table | Columns |
|-------|---------|
| `md_molecule` | `id`, `name` UNIQUE, `is_combination`, `therapeutic_area` [P] |
| `md_salt` | `id`, `name` UNIQUE, `molecule_id` FK |
| `md_product_family` | `id`, `name` UNIQUE, `molecule_id` FK, `is_focus`, `notes` |
| `md_corporation` | `id`, `name` UNIQUE, `is_client` |
| `md_manufacturer` | `id`, `name` UNIQUE, `corporation_id` FK |
| `md_product_group` | `id`, `name` UNIQUE |
| `md_product` | `id`, `name` UNIQUE, `product_group_id` FK, `manufacturer_id` FK, `market_type` CHECK, `launch_month`, `labeler_code` |
| `md_sku` | `id`, `ndc_code`, `ndc_label`, `pack_desc`, `strength`, `pack_size`, `pack_quantity`, `rx_status`, `product_id` FK, `salt_id` FK, `dosage_form_id` FK, `product_family_id` FK; UNIQUE(`ndc_label`,`pack_desc`) |

### Market facts
| Table | Columns |
|-------|---------|
| `mkt_record` | `id`, `batch_id` FK, `source_row_no`, `sku_id` FK, `channel_id` FK, denormalised analytic keys (`product_family_id`, `molecule_id`, `corporation_id`, `manufacturer_id`, `dosage_form_id`, `super_channel_id`, `market_type`), `mapping_key`, `mapping_derived`, `lifecycle_status`, `dq_flags`; UNIQUE(`batch_id`,`sku_id`,`channel_id`) |
| `mkt_annual_value` | PK(`record_id`,`mat_year`), `sales_usd`, `units`, `eaches` (NUMERIC(18,2), nullable) |
| `mkt_monthly_value` | PK(`record_id`,`period_month`), `sales_usd`, `units`, `eaches` |

### Import, workflow and system
| Table | Purpose |
|-------|---------|
| `imp_batch` | One uploaded file: SHA-256, sheet, status (`VALIDATING`, `VALIDATED`, `FAILED`, `PENDING_APPROVAL`, `PUBLISHED`, `REJECTED`, `SUPERSEDED`), row counts, DQ score, source vs loaded totals (JSON), reconciliation status, maker, checker |
| `imp_issue` | Row-level data quality issues: severity, rule code, field, value, message, status |
| `wf_approval_request` | Maker-checker requests: type, entity, payload (JSON), previous payload, status, requester, decider, comment, signature meaning |
| `sys_record_history` | Append-only change history: entity, action, before/after JSON, user, time, reason |
| `sys_notification` | In-app notifications per user or role |
| `sys_setting` | Key/value application settings |
| `usr_data_scope` | Row-level data scope: user → allowed product families (no rows = all) |
| `ai_interaction` | Every AI question/answer with mode, provider, sources and latency |
| `ai_insight` | Generated insights and recommendations with human review status |
| `users`, `refresh_tokens`, `email_verification_tokens`, `audit_logs` | From the starter pack (roles extended) |
