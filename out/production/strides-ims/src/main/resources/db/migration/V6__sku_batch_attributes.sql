-- Each upload's own strength and pack for every SKU it loads. The SKU master (md_sku) keeps the values from the first
-- upload and is not changed; when a later upload gives an SKU a different strength or pack, that upload's sales are
-- counted under a new variant (md_product_variant) using these values. Additive only.
CREATE TABLE mkt_sku_batch_attr (
    batch_id       BIGINT        NOT NULL REFERENCES imp_batch(id),
    sku_id         BIGINT        NOT NULL REFERENCES md_sku(id),
    strength       VARCHAR(50),
    pack_size      INTEGER       NOT NULL,
    pack_quantity  NUMERIC(18,4) NOT NULL,
    PRIMARY KEY (batch_id, sku_id)
);
