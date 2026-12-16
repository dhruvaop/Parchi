-- Soft-delete a parchi. NULL means the slip is still visible.
-- The row and its lines stay. udhaar_records, rate_history and audit_logs are not touched
-- (the runtime role may only SELECT and INSERT those three).
-- parchi_app already has table-level UPDATE on parchi_orders, which covers this new column.
-- Not a partial index: H2 (the test database) cannot create one.
ALTER TABLE parchi_orders ADD COLUMN deleted_at TIMESTAMP WITH TIME ZONE;
CREATE INDEX ix_po_shop_deleted_created ON parchi_orders (shop_id, deleted_at, created_at);
