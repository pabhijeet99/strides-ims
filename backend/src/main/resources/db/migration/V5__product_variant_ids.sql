-- Stored ids for Strides' product and variant definitions (Power BI DAX, US rule):
--   Product = molecule (Combined Molecule, md_product_family) + dosage form (NFC123 / Form TLC3, lkp_dosage_form)
--   Variant = product + strength + size (Pack Size and Pack Quantity)
-- An id is created the first time a product or variant appears in a published upload and is never changed or reused.
-- Additive only: no existing table, record or id is modified.

CREATE TABLE md_dosage_product (
    id                  BIGSERIAL PRIMARY KEY,
    product_family_id   BIGINT       NOT NULL REFERENCES md_product_family(id),
    dosage_form_id      BIGINT       NOT NULL REFERENCES lkp_dosage_form(id),
    first_batch_id      BIGINT       REFERENCES imp_batch(id),
    created_date        TIMESTAMP    NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_dosage_product UNIQUE (product_family_id, dosage_form_id)
);

CREATE TABLE md_product_variant (
    id                  BIGSERIAL PRIMARY KEY,
    dosage_product_id   BIGINT        NOT NULL REFERENCES md_dosage_product(id),
    strength            VARCHAR(50)   NOT NULL,
    pack_size           INTEGER       NOT NULL,
    pack_quantity       NUMERIC(18,4) NOT NULL,
    first_batch_id      BIGINT        REFERENCES imp_batch(id),
    created_date        TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_product_variant UNIQUE (dosage_product_id, strength, pack_size, pack_quantity)
);
CREATE INDEX idx_variant_product ON md_product_variant(dosage_product_id);

-- Ids for data already loaded: in the order of the upload where each first appeared, then by name.
INSERT INTO md_dosage_product (product_family_id, dosage_form_id, first_batch_id)
SELECT k.product_family_id, k.dosage_form_id, k.first_batch
FROM (SELECT r.product_family_id, r.dosage_form_id, MIN(r.batch_id) AS first_batch
      FROM mkt_record r GROUP BY r.product_family_id, r.dosage_form_id) k
JOIN md_product_family f ON f.id = k.product_family_id
JOIN lkp_dosage_form d ON d.id = k.dosage_form_id
ORDER BY k.first_batch, f.name, d.name;

INSERT INTO md_product_variant (dosage_product_id, strength, pack_size, pack_quantity, first_batch_id)
SELECT p.id, k.strength, k.pack_size, k.pack_quantity, k.first_batch
FROM (SELECT r.product_family_id, r.dosage_form_id, COALESCE(s.strength, '') AS strength, s.pack_size, s.pack_quantity,
             MIN(r.batch_id) AS first_batch
      FROM mkt_record r JOIN md_sku s ON s.id = r.sku_id
      GROUP BY 1, 2, 3, 4, 5) k
JOIN md_dosage_product p ON p.product_family_id = k.product_family_id AND p.dosage_form_id = k.dosage_form_id
ORDER BY k.first_batch, p.id, k.strength, k.pack_size, k.pack_quantity;
