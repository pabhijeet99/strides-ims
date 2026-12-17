-- =============================================================
-- V2: Strides Market Intelligence schema
-- Source: IQVIA_MAT Mar26.xlsx  (see docs/DATABASE_DESIGN.md)
-- Audit columns follow the starter pack's BaseEntity convention.
-- =============================================================

-- ---------- Lookups ----------
CREATE TABLE lkp_super_channel (
    id                  BIGSERIAL PRIMARY KEY,
    name                VARCHAR(50)  NOT NULL,
    sort_order          INTEGER      NOT NULL DEFAULT 0,
    created_by          VARCHAR(255),
    updated_by          VARCHAR(255),
    created_date        TIMESTAMP,
    last_modified_date  TIMESTAMP,
    is_deleted          BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    version             BIGINT,
    CONSTRAINT uk_super_channel_name UNIQUE (name)
);

CREATE TABLE lkp_channel (
    id                  BIGSERIAL PRIMARY KEY,
    name                VARCHAR(100) NOT NULL,
    super_channel_id    BIGINT       NOT NULL REFERENCES lkp_super_channel(id),
    created_by          VARCHAR(255),
    updated_by          VARCHAR(255),
    created_date        TIMESTAMP,
    last_modified_date  TIMESTAMP,
    is_deleted          BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    version             BIGINT,
    CONSTRAINT uk_channel_name UNIQUE (name)
);
CREATE INDEX idx_channel_super ON lkp_channel(super_channel_id);

CREATE TABLE lkp_dosage_form (
    id                  BIGSERIAL PRIMARY KEY,
    code                VARCHAR(10)  NOT NULL,
    name                VARCHAR(100) NOT NULL,
    description         VARCHAR(255),
    created_by          VARCHAR(255),
    updated_by          VARCHAR(255),
    created_date        TIMESTAMP,
    last_modified_date  TIMESTAMP,
    is_deleted          BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    version             BIGINT,
    CONSTRAINT uk_dosage_form_name UNIQUE (name)
);

-- ---------- Master data ----------
CREATE TABLE md_molecule (
    id                  BIGSERIAL PRIMARY KEY,
    name                VARCHAR(200) NOT NULL,
    is_combination      BOOLEAN      NOT NULL DEFAULT FALSE,
    therapeutic_area    VARCHAR(100),
    created_by          VARCHAR(255),
    updated_by          VARCHAR(255),
    created_date        TIMESTAMP,
    last_modified_date  TIMESTAMP,
    is_deleted          BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    version             BIGINT,
    CONSTRAINT uk_molecule_name UNIQUE (name)
);

CREATE TABLE md_salt (
    id                  BIGSERIAL PRIMARY KEY,
    name                VARCHAR(255) NOT NULL,
    molecule_id         BIGINT       NOT NULL REFERENCES md_molecule(id),
    created_by          VARCHAR(255),
    updated_by          VARCHAR(255),
    created_date        TIMESTAMP,
    last_modified_date  TIMESTAMP,
    is_deleted          BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    version             BIGINT,
    CONSTRAINT uk_salt_name UNIQUE (name)
);
CREATE INDEX idx_salt_molecule ON md_salt(molecule_id);

CREATE TABLE md_product_family (
    id                  BIGSERIAL PRIMARY KEY,
    name                VARCHAR(150) NOT NULL,
    molecule_id         BIGINT       NOT NULL REFERENCES md_molecule(id),
    is_focus            BOOLEAN      NOT NULL DEFAULT TRUE,
    notes               VARCHAR(1000),
    created_by          VARCHAR(255),
    updated_by          VARCHAR(255),
    created_date        TIMESTAMP,
    last_modified_date  TIMESTAMP,
    is_deleted          BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    version             BIGINT,
    CONSTRAINT uk_product_family_name UNIQUE (name)
);
CREATE INDEX idx_family_molecule ON md_product_family(molecule_id);

CREATE TABLE md_corporation (
    id                  BIGSERIAL PRIMARY KEY,
    name                VARCHAR(150) NOT NULL,
    is_client           BOOLEAN      NOT NULL DEFAULT FALSE,
    created_by          VARCHAR(255),
    updated_by          VARCHAR(255),
    created_date        TIMESTAMP,
    last_modified_date  TIMESTAMP,
    is_deleted          BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    version             BIGINT,
    CONSTRAINT uk_corporation_name UNIQUE (name)
);

CREATE TABLE md_manufacturer (
    id                  BIGSERIAL PRIMARY KEY,
    name                VARCHAR(150) NOT NULL,
    corporation_id      BIGINT       NOT NULL REFERENCES md_corporation(id),
    created_by          VARCHAR(255),
    updated_by          VARCHAR(255),
    created_date        TIMESTAMP,
    last_modified_date  TIMESTAMP,
    is_deleted          BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    version             BIGINT,
    CONSTRAINT uk_manufacturer_name UNIQUE (name)
);
CREATE INDEX idx_manufacturer_corp ON md_manufacturer(corporation_id);

CREATE TABLE md_product_group (
    id                  BIGSERIAL PRIMARY KEY,
    name                VARCHAR(150) NOT NULL,
    created_by          VARCHAR(255),
    updated_by          VARCHAR(255),
    created_date        TIMESTAMP,
    last_modified_date  TIMESTAMP,
    is_deleted          BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    version             BIGINT,
    CONSTRAINT uk_product_group_name UNIQUE (name)
);

CREATE TABLE md_product (
    id                  BIGSERIAL PRIMARY KEY,
    name                VARCHAR(200) NOT NULL,
    product_group_id    BIGINT       NOT NULL REFERENCES md_product_group(id),
    manufacturer_id     BIGINT       NOT NULL REFERENCES md_manufacturer(id),
    market_type         VARCHAR(20)  NOT NULL,
    launch_month        DATE,
    labeler_code        VARCHAR(20),
    created_by          VARCHAR(255),
    updated_by          VARCHAR(255),
    created_date        TIMESTAMP,
    last_modified_date  TIMESTAMP,
    is_deleted          BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    version             BIGINT,
    CONSTRAINT uk_product_name UNIQUE (name),
    CONSTRAINT ck_product_market_type CHECK (market_type IN ('BRAND', 'GENERIC', 'BRANDED GENERIC'))
);
CREATE INDEX idx_product_group ON md_product(product_group_id);
CREATE INDEX idx_product_manufacturer ON md_product(manufacturer_id);

CREATE TABLE md_sku (
    id                  BIGSERIAL PRIMARY KEY,
    ndc_code            VARCHAR(11)  NOT NULL,
    ndc_label           VARCHAR(150) NOT NULL,
    pack_desc           VARCHAR(150) NOT NULL,
    strength            VARCHAR(50),
    pack_size           INTEGER      NOT NULL,
    pack_quantity       NUMERIC(12,2) NOT NULL,
    rx_status           VARCHAR(10)  NOT NULL DEFAULT 'Rx',
    product_id          BIGINT       NOT NULL REFERENCES md_product(id),
    salt_id             BIGINT       NOT NULL REFERENCES md_salt(id),
    dosage_form_id      BIGINT       NOT NULL REFERENCES lkp_dosage_form(id),
    product_family_id   BIGINT       NOT NULL REFERENCES md_product_family(id),
    created_by          VARCHAR(255),
    updated_by          VARCHAR(255),
    created_date        TIMESTAMP,
    last_modified_date  TIMESTAMP,
    is_deleted          BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    version             BIGINT,
    CONSTRAINT uk_sku_ndc_pack UNIQUE (ndc_label, pack_desc),
    CONSTRAINT ck_sku_pack CHECK (pack_size > 0 AND pack_quantity > 0)
);
CREATE INDEX idx_sku_ndc_code ON md_sku(ndc_code);
CREATE INDEX idx_sku_product ON md_sku(product_id);
CREATE INDEX idx_sku_family ON md_sku(product_family_id);

-- ---------- Import ----------
CREATE TABLE imp_batch (
    id                      BIGSERIAL PRIMARY KEY,
    file_name               VARCHAR(255) NOT NULL,
    file_size               BIGINT       NOT NULL,
    file_sha256             VARCHAR(64)  NOT NULL,
    sheet_name              VARCHAR(100),
    period_label            VARCHAR(50),
    status                  VARCHAR(30)  NOT NULL,
    total_rows              INTEGER      NOT NULL DEFAULT 0,
    loaded_rows             INTEGER      NOT NULL DEFAULT 0,
    error_rows              INTEGER      NOT NULL DEFAULT 0,
    warning_rows            INTEGER      NOT NULL DEFAULT 0,
    dq_score                NUMERIC(5,2),
    source_totals           TEXT,
    loaded_totals           TEXT,
    reconciliation_status   VARCHAR(20),
    message                 VARCHAR(2000),
    uploaded_by_id          BIGINT REFERENCES users(id),
    uploaded_by_name        VARCHAR(255),
    approved_by_id          BIGINT REFERENCES users(id),
    approved_by_name        VARCHAR(255),
    approved_at             TIMESTAMP,
    published_at            TIMESTAMP,
    processing_ms           BIGINT,
    created_by              VARCHAR(255),
    updated_by              VARCHAR(255),
    created_date            TIMESTAMP,
    last_modified_date      TIMESTAMP,
    is_deleted              BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active               BOOLEAN      NOT NULL DEFAULT TRUE,
    version                 BIGINT,
    CONSTRAINT ck_batch_status CHECK (status IN ('VALIDATING','VALIDATED','FAILED','PENDING_APPROVAL','PUBLISHED','REJECTED','SUPERSEDED')),
    CONSTRAINT ck_batch_recon CHECK (reconciliation_status IS NULL OR reconciliation_status IN ('MATCHED','MISMATCH'))
);
CREATE INDEX idx_batch_status ON imp_batch(status);
CREATE UNIQUE INDEX uk_batch_single_published ON imp_batch(status) WHERE status = 'PUBLISHED';

CREATE TABLE imp_issue (
    id              BIGSERIAL PRIMARY KEY,
    batch_id        BIGINT       NOT NULL REFERENCES imp_batch(id),
    row_no          INTEGER,
    severity        VARCHAR(10)  NOT NULL,
    rule_code       VARCHAR(50)  NOT NULL,
    field_name      VARCHAR(100),
    field_value     VARCHAR(500),
    message         VARCHAR(1000) NOT NULL,
    status          VARCHAR(20)  NOT NULL DEFAULT 'OPEN',
    resolved_by     VARCHAR(255),
    resolved_at     TIMESTAMP,
    resolution_note VARCHAR(1000),
    CONSTRAINT ck_issue_severity CHECK (severity IN ('ERROR','WARNING','INFO')),
    CONSTRAINT ck_issue_status CHECK (status IN ('OPEN','ACKNOWLEDGED','RESOLVED'))
);
CREATE INDEX idx_issue_batch ON imp_issue(batch_id, severity);
CREATE INDEX idx_issue_rule ON imp_issue(batch_id, rule_code);

-- ---------- Market facts ----------
CREATE TABLE mkt_record (
    id                  BIGSERIAL PRIMARY KEY,
    batch_id            BIGINT       NOT NULL REFERENCES imp_batch(id),
    source_row_no       INTEGER      NOT NULL,
    sku_id              BIGINT       NOT NULL REFERENCES md_sku(id),
    channel_id          BIGINT       NOT NULL REFERENCES lkp_channel(id),
    product_family_id   BIGINT       NOT NULL REFERENCES md_product_family(id),
    molecule_id         BIGINT       NOT NULL REFERENCES md_molecule(id),
    corporation_id      BIGINT       NOT NULL REFERENCES md_corporation(id),
    manufacturer_id     BIGINT       NOT NULL REFERENCES md_manufacturer(id),
    dosage_form_id      BIGINT       NOT NULL REFERENCES lkp_dosage_form(id),
    super_channel_id    BIGINT       NOT NULL REFERENCES lkp_super_channel(id),
    market_type         VARCHAR(20)  NOT NULL,
    mapping_key         VARCHAR(400),
    mapping_derived     BOOLEAN      NOT NULL DEFAULT FALSE,
    lifecycle_status    VARCHAR(20),
    dq_flags            VARCHAR(500),
    CONSTRAINT uk_record_business_key UNIQUE (batch_id, sku_id, channel_id),
    CONSTRAINT ck_record_lifecycle CHECK (lifecycle_status IS NULL OR lifecycle_status IN ('NEW','DISCONTINUED','GROWING','DECLINING','STABLE','INACTIVE'))
);
CREATE INDEX idx_record_batch_family ON mkt_record(batch_id, product_family_id);
CREATE INDEX idx_record_batch_corp ON mkt_record(batch_id, corporation_id);
CREATE INDEX idx_record_batch_channel ON mkt_record(batch_id, channel_id);

CREATE TABLE mkt_annual_value (
    record_id   BIGINT        NOT NULL REFERENCES mkt_record(id) ON DELETE CASCADE,
    mat_year    SMALLINT      NOT NULL,
    sales_usd   NUMERIC(18,2),
    units       NUMERIC(18,2),
    eaches      NUMERIC(18,2),
    PRIMARY KEY (record_id, mat_year),
    CONSTRAINT ck_annual_non_negative CHECK (COALESCE(sales_usd,0) >= 0 AND COALESCE(units,0) >= 0 AND COALESCE(eaches,0) >= 0)
);
CREATE INDEX idx_annual_year ON mkt_annual_value(mat_year);

CREATE TABLE mkt_monthly_value (
    record_id     BIGINT        NOT NULL REFERENCES mkt_record(id) ON DELETE CASCADE,
    period_month  DATE          NOT NULL,
    sales_usd     NUMERIC(18,2),
    units         NUMERIC(18,2),
    eaches        NUMERIC(18,2),
    PRIMARY KEY (record_id, period_month),
    CONSTRAINT ck_monthly_non_negative CHECK (COALESCE(sales_usd,0) >= 0 AND COALESCE(units,0) >= 0 AND COALESCE(eaches,0) >= 0)
);
CREATE INDEX idx_monthly_period ON mkt_monthly_value(period_month);

-- ---------- Workflow ----------
CREATE TABLE wf_approval_request (
    id                  BIGSERIAL PRIMARY KEY,
    request_type        VARCHAR(40)  NOT NULL,
    entity_type         VARCHAR(60)  NOT NULL,
    entity_id           BIGINT,
    title               VARCHAR(300) NOT NULL,
    payload             TEXT,
    previous_payload    TEXT,
    justification       VARCHAR(1000),
    status              VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    requested_by_id     BIGINT       NOT NULL REFERENCES users(id),
    requested_by_name   VARCHAR(255) NOT NULL,
    requested_at        TIMESTAMP    NOT NULL,
    decided_by_id       BIGINT REFERENCES users(id),
    decided_by_name     VARCHAR(255),
    decided_at          TIMESTAMP,
    decision_comment    VARCHAR(1000),
    signature_meaning   VARCHAR(50),
    created_by          VARCHAR(255),
    updated_by          VARCHAR(255),
    created_date        TIMESTAMP,
    last_modified_date  TIMESTAMP,
    is_deleted          BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    version             BIGINT,
    CONSTRAINT ck_approval_status CHECK (status IN ('PENDING','APPROVED','REJECTED','CANCELLED')),
    CONSTRAINT ck_approval_maker_checker CHECK (decided_by_id IS NULL OR decided_by_id <> requested_by_id)
);
CREATE INDEX idx_approval_status ON wf_approval_request(status, request_type);
CREATE INDEX idx_approval_entity ON wf_approval_request(entity_type, entity_id);

-- ---------- System ----------
CREATE TABLE sys_record_history (
    id              BIGSERIAL PRIMARY KEY,
    entity_type     VARCHAR(60)  NOT NULL,
    entity_id       BIGINT,
    action          VARCHAR(40)  NOT NULL,
    before_json     TEXT,
    after_json      TEXT,
    reason          VARCHAR(1000),
    changed_by      VARCHAR(255) NOT NULL,
    changed_at      TIMESTAMP    NOT NULL
);
CREATE INDEX idx_history_entity ON sys_record_history(entity_type, entity_id);
CREATE INDEX idx_history_changed_at ON sys_record_history(changed_at);

CREATE TABLE sys_notification (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT REFERENCES users(id),
    target_role     VARCHAR(30),
    title           VARCHAR(200) NOT NULL,
    message         VARCHAR(1000),
    severity        VARCHAR(10)  NOT NULL DEFAULT 'INFO',
    link            VARCHAR(300),
    created_at      TIMESTAMP    NOT NULL
);
CREATE INDEX idx_notification_user ON sys_notification(user_id, created_at);
CREATE INDEX idx_notification_role ON sys_notification(target_role, created_at);

CREATE TABLE sys_notification_read (
    notification_id BIGINT NOT NULL REFERENCES sys_notification(id) ON DELETE CASCADE,
    user_id         BIGINT NOT NULL REFERENCES users(id),
    read_at         TIMESTAMP NOT NULL,
    PRIMARY KEY (notification_id, user_id)
);

CREATE TABLE sys_setting (
    setting_key     VARCHAR(100) PRIMARY KEY,
    setting_value   VARCHAR(1000),
    category        VARCHAR(50)  NOT NULL,
    value_type      VARCHAR(20)  NOT NULL DEFAULT 'STRING',
    description     VARCHAR(500),
    updated_by      VARCHAR(255),
    updated_at      TIMESTAMP
);

CREATE TABLE usr_data_scope (
    id                  BIGSERIAL PRIMARY KEY,
    user_id             BIGINT NOT NULL REFERENCES users(id),
    product_family_id   BIGINT NOT NULL REFERENCES md_product_family(id),
    granted_by          VARCHAR(255),
    granted_at          TIMESTAMP,
    CONSTRAINT uk_scope_user_family UNIQUE (user_id, product_family_id)
);

-- ---------- AI ----------
CREATE TABLE ai_interaction (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT REFERENCES users(id),
    user_email      VARCHAR(255),
    question        VARCHAR(4000) NOT NULL,
    intent          VARCHAR(50),
    answer          TEXT,
    mode            VARCHAR(10)  NOT NULL,
    provider        VARCHAR(30),
    model           VARCHAR(100),
    sources         TEXT,
    latency_ms      BIGINT,
    created_at      TIMESTAMP    NOT NULL,
    CONSTRAINT ck_ai_mode CHECK (mode IN ('LIVE','DEMO'))
);
CREATE INDEX idx_ai_interaction_user ON ai_interaction(user_id, created_at);

CREATE TABLE ai_insight (
    id              BIGSERIAL PRIMARY KEY,
    batch_id        BIGINT REFERENCES imp_batch(id),
    category        VARCHAR(20)  NOT NULL,
    title           VARCHAR(300) NOT NULL,
    detail          VARCHAR(3000),
    severity        VARCHAR(10)  NOT NULL DEFAULT 'INFO',
    evidence        TEXT,
    entity_type     VARCHAR(60),
    entity_id       BIGINT,
    generated_by    VARCHAR(20)  NOT NULL,
    mode            VARCHAR(10)  NOT NULL,
    status          VARCHAR(20)  NOT NULL DEFAULT 'PENDING_REVIEW',
    reviewed_by     VARCHAR(255),
    reviewed_at     TIMESTAMP,
    review_comment  VARCHAR(1000),
    created_at      TIMESTAMP    NOT NULL,
    CONSTRAINT ck_insight_category CHECK (category IN ('OBSERVATION','TREND','RISK','ACTION','NEXT_STEP','SUMMARY')),
    CONSTRAINT ck_insight_status CHECK (status IN ('PENDING_REVIEW','ACCEPTED','DISMISSED')),
    CONSTRAINT ck_insight_severity CHECK (severity IN ('INFO','LOW','MEDIUM','HIGH'))
);
CREATE INDEX idx_insight_batch ON ai_insight(batch_id, category);

-- ---------- Users: widen role column for new roles ----------
ALTER TABLE users ALTER COLUMN role TYPE VARCHAR(30);
