-- Stage 4: weigh-in line statuses, immutable rate-unit snapshot, udhaar display name.
ALTER TABLE parchi_lines DROP CONSTRAINT ck_pl_status;
ALTER TABLE parchi_lines ADD CONSTRAINT ck_pl_status CHECK (line_status IN
    ('PENDING', 'MATCHED', 'WEIGHED', 'FULFILLED', 'PARTIAL', 'SUBSTITUTED', 'OUT_OF_STOCK', 'MISSING_RATE'));
-- Unit the unit_rate_snapshot is priced per (frozen together with the snapshot; rate-card unit edits never re-price a parchi).
ALTER TABLE parchi_lines ADD COLUMN rate_unit_snapshot VARCHAR(8);
ALTER TABLE udhaar_records ADD COLUMN customer_name VARCHAR(80);
CREATE INDEX ix_ur_order ON udhaar_records (parchi_order_id);
