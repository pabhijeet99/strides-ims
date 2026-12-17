package com.technoboost.masterdata;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Metadata for every master/lookup entity derived from the workbook. The same
 * definitions drive validation, generic CRUD SQL, the approval diff and the UI
 * forms (served to the frontend), so a new attribute is added in one place.
 */
public final class MasterDataRegistry {

    public enum FieldType { TEXT, BOOL, INT, DECIMAL, DATE, FK, ENUM }

    public record Field(String name, String column, String label, FieldType type, boolean required, Integer maxLength,
                        String pattern, String ref, List<String> options, boolean listed, String help) {
        static Field text(String name, String column, String label, boolean required, int max) {
            return new Field(name, column, label, FieldType.TEXT, required, max, null, null, null, true, null);
        }

        static Field bool(String name, String column, String label) {
            return new Field(name, column, label, FieldType.BOOL, false, null, null, null, null, true, null);
        }

        static Field fk(String name, String column, String label, String ref, boolean required) {
            return new Field(name, column, label, FieldType.FK, required, null, null, ref, null, true, null);
        }

        Field pattern(String p, String help) {
            return new Field(name, column, label, type, required, maxLength, p, ref, options, listed, help);
        }

        Field hidden() {
            return new Field(name, column, label, type, required, maxLength, pattern, ref, options, false, help);
        }
    }

    public record Entity(String type, String table, String label, String singular, String description,
                         List<Field> fields, String usageSql, List<String> uniqueKey, String workbookColumn) {
    }

    private static final Field ACTIVE = Field.bool("active", "is_active", "Active");

    private static final Map<String, Entity> ENTITIES = new LinkedHashMap<>();

    static {
        add(new Entity("product-families", "md_product_family", "Product Families", "Product family",
                "Strides product families tracked in the IQVIA extract (workbook column A, Product Mapping).",
                List.of(Field.text("name", "name", "Name", true, 150),
                        Field.fk("moleculeId", "molecule_id", "Molecule", "molecules", true),
                        Field.bool("focus", "is_focus", "Focus family"),
                        Field.text("notes", "notes", "Notes", false, 1000).hidden(), ACTIVE),
                "SELECT COUNT(*) FROM mkt_record WHERE batch_id = :b AND product_family_id = :id", List.of("name"), "A · Product Mapping"));
        add(new Entity("molecules", "md_molecule", "Molecules", "Molecule",
                "Active molecules; '!' separates components of a combination (column B).",
                List.of(Field.text("name", "name", "Name", true, 200),
                        Field.bool("combination", "is_combination", "Combination"),
                        Field.text("therapeuticArea", "therapeutic_area", "Therapeutic area", false, 100), ACTIVE),
                "SELECT COUNT(*) FROM mkt_record WHERE batch_id = :b AND molecule_id = :id", List.of("name"), "B · Combined Molecule"));
        add(new Entity("salts", "md_salt", "Salts", "Salt", "Molecule salt forms (column C).",
                List.of(Field.text("name", "name", "Name", true, 255),
                        Field.fk("moleculeId", "molecule_id", "Molecule", "molecules", true), ACTIVE),
                "SELECT COUNT(*) FROM md_sku WHERE salt_id = :id AND is_deleted = FALSE", List.of("name"), "C · Combined Salt"));
        add(new Entity("dosage-forms", "lkp_dosage_form", "Dosage Forms", "Dosage form",
                "IQVIA TLC3 form codes and descriptions (column D).",
                List.of(Field.text("code", "code", "TLC3 code", true, 10).pattern("^\\S{1,10}$", "No spaces"),
                        Field.text("name", "name", "Full label", true, 100),
                        Field.text("description", "description", "Description", false, 255), ACTIVE),
                "SELECT COUNT(*) FROM mkt_record WHERE batch_id = :b AND dosage_form_id = :id", List.of("name"), "D · Form (TLC3)"));
        add(new Entity("super-channels", "lkp_super_channel", "Super Channels", "Super channel",
                "Retail / Non-Retail / Mail (column E).",
                List.of(Field.text("name", "name", "Name", true, 50),
                        new Field("sortOrder", "sort_order", "Sort order", FieldType.INT, false, null, null, null, null, true, null), ACTIVE),
                "SELECT COUNT(*) FROM mkt_record WHERE batch_id = :b AND super_channel_id = :id", List.of("name"), "E · Super Channel"));
        add(new Entity("channels", "lkp_channel", "Channels", "Channel", "Outlet channels (column F).",
                List.of(Field.text("name", "name", "Name", true, 100),
                        Field.fk("superChannelId", "super_channel_id", "Super channel", "super-channels", true), ACTIVE),
                "SELECT COUNT(*) FROM mkt_record WHERE batch_id = :b AND channel_id = :id", List.of("name"), "F · Channel"));
        add(new Entity("corporations", "md_corporation", "Corporations", "Corporation",
                "Parent companies (column G). Exactly one should be flagged as the client (Strides).",
                List.of(Field.text("name", "name", "Name", true, 150),
                        Field.bool("client", "is_client", "Client (Strides)"), ACTIVE),
                "SELECT COUNT(*) FROM mkt_record WHERE batch_id = :b AND corporation_id = :id", List.of("name"), "G · Corporation"));
        add(new Entity("manufacturers", "md_manufacturer", "Manufacturers", "Manufacturer",
                "Labelers / manufacturers and their corporation (column H).",
                List.of(Field.text("name", "name", "Name", true, 150),
                        Field.fk("corporationId", "corporation_id", "Corporation", "corporations", true), ACTIVE),
                "SELECT COUNT(*) FROM mkt_record WHERE batch_id = :b AND manufacturer_id = :id", List.of("name"), "H · Manufacturer"));
        add(new Entity("product-groups", "md_product_group", "Product Groups", "Product group",
                "Brand / product group (column M, Product Sum).",
                List.of(Field.text("name", "name", "Name", true, 150), ACTIVE),
                "SELECT COUNT(*) FROM md_product WHERE product_group_id = :id AND is_deleted = FALSE", List.of("name"), "M · Product Sum"));
        add(new Entity("products", "md_product", "Products", "Product",
                "IQVIA products with launch month and labeler (columns N, O).",
                List.of(Field.text("name", "name", "Name", true, 200),
                        Field.fk("productGroupId", "product_group_id", "Product group", "product-groups", true),
                        Field.fk("manufacturerId", "manufacturer_id", "Manufacturer", "manufacturers", true),
                        new Field("marketType", "market_type", "Brand / generic", FieldType.ENUM, true, null, null, null,
                                List.of("BRAND", "GENERIC", "BRANDED GENERIC"), true, null),
                        new Field("launchMonth", "launch_month", "Launch month", FieldType.DATE, false, null, null, null, null, true, null),
                        Field.text("labelerCode", "labeler_code", "Labeler code", false, 20), ACTIVE),
                "SELECT COUNT(*) FROM md_sku WHERE product_id = :id AND is_deleted = FALSE", List.of("name"), "N · Product, O · Brand/Generic"));
        add(new Entity("skus", "md_sku", "SKUs (NDC)", "SKU",
                "Pack-level items identified by NDC + pack (columns I–L, P, Q).",
                List.of(Field.text("ndcCode", "ndc_code", "NDC code", true, 12).pattern("^[A-Z]?\\d{10,11}$", "11-digit NDC, optionally with one IQVIA letter prefix"),
                        Field.text("ndcLabel", "ndc_label", "NDC label", true, 150),
                        Field.text("packDesc", "pack_desc", "Pack", true, 150),
                        Field.text("strength", "strength", "Strength", false, 50),
                        new Field("packSize", "pack_size", "Pack size", FieldType.INT, true, null, null, null, null, true, "> 0"),
                        new Field("packQuantity", "pack_quantity", "Pack quantity", FieldType.DECIMAL, true, null, null, null, null, true, "> 0"),
                        Field.text("rxStatus", "rx_status", "Rx status", true, 10),
                        Field.fk("productId", "product_id", "Product", "products", true),
                        Field.fk("saltId", "salt_id", "Salt", "salts", true).hidden(),
                        Field.fk("dosageFormId", "dosage_form_id", "Dosage form", "dosage-forms", true),
                        Field.fk("productFamilyId", "product_family_id", "Product family", "product-families", true), ACTIVE),
                "SELECT COUNT(*) FROM mkt_record WHERE batch_id = :b AND sku_id = :id", List.of("ndcLabel", "packDesc"), "I–L, P, Q"));
    }

    private static void add(Entity e) {
        ENTITIES.put(e.type(), e);
    }

    private MasterDataRegistry() {
    }

    public static Map<String, Entity> all() {
        return ENTITIES;
    }

    public static Entity get(String type) {
        return ENTITIES.get(type);
    }
}
