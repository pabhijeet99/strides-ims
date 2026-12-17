# Database Design

**Engine:** PostgreSQL 17 · **Migrations:** Flyway (`backend/src/main/resources/db/migration`) · Hibernate `ddl-auto: validate` (Flyway owns the schema, as in the starter pack).

## 1. Design principles

* **Normalised masters, long-format facts.** The 73-column wide sheet is split into lookups, master data and two fact tables (annual MAT and monthly). Adding a new month or MAT year needs no schema change.
* **Batch-versioned facts.** Every import is a batch; facts carry `batch_id`. Exactly one batch is `PUBLISHED` (current) at a time; older batches become `SUPERSEDED` but are kept for traceability (ALCOA+ "enduring", "original").
* **Denormalised analytic keys** on `mkt_record` (family, molecule, corporation, manufacturer, form, super channel, market type) avoid 5-table joins on every dashboard query. They are written only by the import process from the normalised masters.
* **Audit columns, soft delete and optimistic locking** on all master and workflow tables via the starter's `BaseEntity`.
* **Append-only history** (`sys_record_history`, `audit_logs`, `ai_interaction`): no update or delete paths in the application.
* JSON payloads are stored as `TEXT` with JSON content to stay portable and simple to inspect.

## 2. Entity relationship diagram

```mermaid
erDiagram
    lkp_super_channel ||--o{ lkp_channel : groups
    md_molecule ||--o{ md_salt : "has salts"
    md_molecule ||--o{ md_product_family : "tracked as"
    md_corporation ||--o{ md_manufacturer : owns
    md_product_group ||--o{ md_product : groups
    md_manufacturer ||--o{ md_product : labels
    md_product ||--o{ md_sku : "packaged as"
    md_salt ||--o{ md_sku : "salt of"
    lkp_dosage_form ||--o{ md_sku : "form of"
    md_product_family ||--o{ md_sku : contains
    imp_batch ||--o{ mkt_record : loads
    imp_batch ||--o{ imp_issue : raises
    md_sku ||--o{ mkt_record : "sold as"
    lkp_channel ||--o{ mkt_record : "sold in"
    mkt_record ||--o{ mkt_annual_value : "MAT values"
    mkt_record ||--o{ mkt_monthly_value : "monthly values"
    users ||--o{ wf_approval_request : "requests / decides"
    users ||--o{ usr_data_scope : "is scoped to"
    md_product_family ||--o{ usr_data_scope : "visible to"
    users ||--o{ sys_notification : receives
    users ||--o{ ai_interaction : asks
    users ||--o{ ai_insight : reviews
    users ||--o{ audit_logs : "acts (request log)"

    mkt_record {
        bigint id PK
        bigint batch_id FK
        int source_row_no
        bigint sku_id FK
        bigint channel_id FK
        bigint product_family_id
        bigint corporation_id
        varchar lifecycle_status
        varchar dq_flags
    }
    mkt_annual_value {
        bigint record_id PK
        smallint mat_year PK
        numeric sales_usd
        numeric units
        numeric eaches
    }
    mkt_monthly_value {
        bigint record_id PK
        date period_month PK
        numeric sales_usd
        numeric units
        numeric eaches
    }
    md_sku {
        bigint id PK
        varchar ndc_code
        varchar ndc_label
        varchar pack_desc
        varchar strength
        bigint product_family_id FK
    }
    imp_batch {
        bigint id PK
        varchar file_sha256
        varchar status
        int total_rows
        numeric dq_score
        text source_totals
        text loaded_totals
    }
```

## 3. Keys, constraints and indexes

| Table | Key / constraint | Index (purpose) |
|-------|------------------|-----------------|
| `mkt_record` | UNIQUE(`batch_id`,`sku_id`,`channel_id`) — the business key BR-1 | (`batch_id`,`product_family_id`), (`batch_id`,`corporation_id`), (`batch_id`,`channel_id`) for dashboard filters |
| `mkt_annual_value` | PK(`record_id`,`mat_year`); CHECK values ≥ 0 | (`mat_year`) |
| `mkt_monthly_value` | PK(`record_id`,`period_month`); CHECK values ≥ 0 | (`period_month`) |
| `md_*` | UNIQUE(`name`) on every master | FKs indexed |
| `md_product` | CHECK `market_type IN ('BRAND','GENERIC','BRANDED GENERIC')` | |
| `imp_batch` | CHECK on status values; partial UNIQUE index: only one `PUBLISHED` batch | (`status`) |
| `wf_approval_request` | CHECK status; maker ≠ checker enforced in the service and by CHECK(`decided_by_id <> requested_by_id`) | (`status`,`request_type`) |
| `usr_data_scope` | UNIQUE(`user_id`,`product_family_id`) | |

## 4. Migration scripts

| Script | Content |
|--------|---------|
| `V1__init_schema.sql` | Starter pack (users, tokens, audit logs) — unchanged |
| `V2__market_intelligence_schema.sql` | Lookups, masters, facts, import, workflow, system and AI tables, indexes, constraints |
| `V3__seed_reference_data.sql` | Default application settings |

Business data is never hard-coded: all masters and facts are created by the Excel import process (`ExcelImportService`) from the workbook. Development start-up can auto-import the workbook path configured in `app.import.bootstrap-file` so the demo has data on first run; it goes through the same validation, and the first batch is auto-published by the system account with an audit record stating so.

## 5. Volumes (current workbook)

| Table | Rows |
|-------|-----:|
| `mkt_record` | 27,378 |
| `mkt_annual_value` | ≈ 107,000 (non-blank MAT cells) |
| `mkt_monthly_value` | ≈ 148,000 (non-blank monthly cells) |
| `md_sku` | ≈ 3,000 |
| masters (other) | < 1,000 |
