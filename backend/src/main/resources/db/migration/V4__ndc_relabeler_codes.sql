-- IQVIA reports some packs under proprietary codes (one letter such as R or P + 10-11 digits) instead of an FDA NDC.
ALTER TABLE md_sku ALTER COLUMN ndc_code TYPE VARCHAR(12);
