package com.technoboost.market;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

/**
 * Stored product and variant ids (V5 migration). Product = molecule + dosage form; variant = product + strength +
 * Pack Size + Pack Quantity. On every publish, products and variants seen for the first time get a new id; existing
 * ones keep theirs. A variant uses the upload's own strength and pack for each SKU (mkt_sku_batch_attr), falling back to the
 * SKU master for uploads made before that was recorded, so an SKU whose details change in a new upload gets a new variant id.
 * Nothing else is changed.
 */
@Component
@RequiredArgsConstructor
public class ProductVariantRegistry {

    private final NamedParameterJdbcTemplate jdbc;

    /** Adds ids for products and variants of this batch that have none yet (only new keys, so ids stay consecutive). Returns {newProducts, newVariants}. */
    public int[] register(long batchId) {
        MapSqlParameterSource p = new MapSqlParameterSource("b", batchId);
        int products = jdbc.update("""
                INSERT INTO md_dosage_product (product_family_id, dosage_form_id, first_batch_id)
                SELECT k.product_family_id, k.dosage_form_id, :b
                FROM (SELECT DISTINCT r.product_family_id, r.dosage_form_id FROM mkt_record r WHERE r.batch_id = :b) k
                JOIN md_product_family f ON f.id = k.product_family_id
                JOIN lkp_dosage_form d ON d.id = k.dosage_form_id
                WHERE NOT EXISTS (SELECT 1 FROM md_dosage_product x WHERE x.product_family_id = k.product_family_id AND x.dosage_form_id = k.dosage_form_id)
                ORDER BY f.name, d.name
                ON CONFLICT (product_family_id, dosage_form_id) DO NOTHING""", p);
        int variants = jdbc.update("""
                INSERT INTO md_product_variant (dosage_product_id, strength, pack_size, pack_quantity, first_batch_id)
                SELECT dp.id, k.strength, k.pack_size, k.pack_quantity, :b
                FROM (SELECT DISTINCT r.product_family_id, r.dosage_form_id,
                             COALESCE(CASE WHEN a.sku_id IS NULL THEN s.strength ELSE a.strength END, '') AS strength,
                             COALESCE(a.pack_size, s.pack_size) AS pack_size, COALESCE(a.pack_quantity, s.pack_quantity) AS pack_quantity
                      FROM mkt_record r JOIN md_sku s ON s.id = r.sku_id
                      LEFT JOIN mkt_sku_batch_attr a ON a.batch_id = r.batch_id AND a.sku_id = r.sku_id
                      WHERE r.batch_id = :b) k
                JOIN md_dosage_product dp ON dp.product_family_id = k.product_family_id AND dp.dosage_form_id = k.dosage_form_id
                WHERE NOT EXISTS (SELECT 1 FROM md_product_variant x WHERE x.dosage_product_id = dp.id AND x.strength = k.strength
                                  AND x.pack_size = k.pack_size AND x.pack_quantity = k.pack_quantity)
                ORDER BY dp.id, k.strength, k.pack_size, k.pack_quantity
                ON CONFLICT (dosage_product_id, strength, pack_size, pack_quantity) DO NOTHING""", p);
        return new int[]{products, variants};
    }

    /** "familyId|formId" -> product id. */
    public Map<String, Long> productIds() {
        Map<String, Long> out = new HashMap<>();
        jdbc.query("SELECT id, product_family_id, dosage_form_id FROM md_dosage_product", rs -> {
            out.put(rs.getLong("product_family_id") + "|" + rs.getLong("dosage_form_id"), rs.getLong("id"));
        });
        return out;
    }

    /** "productId|strength|packSize|packQuantity" -> variant id (pack quantity without trailing zeros). */
    public Map<String, Long> variantIds() {
        Map<String, Long> out = new HashMap<>();
        jdbc.query("SELECT id, dosage_product_id, strength, pack_size, pack_quantity FROM md_product_variant", rs -> {
            out.put(variantKey(rs.getLong("dosage_product_id"), rs.getString("strength"), rs.getInt("pack_size"), rs.getBigDecimal("pack_quantity")),
                    rs.getLong("id"));
        });
        return out;
    }

    static String variantKey(long productId, String strength, int packSize, BigDecimal packQuantity) {
        return productId + "|" + strength + "|" + packSize + "|" + (packQuantity == null ? "" : packQuantity.stripTrailingZeros().toPlainString());
    }
}
