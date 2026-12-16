-- Phase 1 status set. Existing SETTLED rows become FINALIZED.
-- payment_status, payment_mode and udhaar_records are retained on purpose:
-- production already has those rows, and this release must not drop tables or columns.
-- The API does not read or write them.
UPDATE parchi_orders SET status = 'FINALIZED' WHERE status = 'SETTLED';

ALTER TABLE parchi_orders DROP CONSTRAINT ck_po_status;
ALTER TABLE parchi_orders ADD CONSTRAINT ck_po_status
    CHECK (status IN ('DRAFT', 'ESTIMATED', 'WEIGHING', 'FINALIZED', 'CANCELLED'));

-- Assamese (as) joins the shop language check. hinglish stays allowed so rows already stored still validate.
ALTER TABLE shops DROP CONSTRAINT ck_shops_lang;
ALTER TABLE shops ADD CONSTRAINT ck_shops_lang CHECK (default_language IN
    ('en','hi','bn','gu','mr','ta','te','kn','ml','pa','or','as','hinglish'));
