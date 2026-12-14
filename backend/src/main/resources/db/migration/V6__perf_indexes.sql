-- V6: DB tuning from the free-tier review (see deploy-research/db/findings.md).
-- Portable: applies on H2 (tests) and PostgreSQL. Verified: 222/222 tests on H2 and on PostgreSQL 17.2.
-- (a) udhaar lookups are ORDER BY id DESC LIMIT n: index them in that order (the old index ended in created_at, which no query uses).
CREATE INDEX ix_ur_shop_cust_id ON udhaar_records (shop_id, customer_ref, id DESC);
DROP INDEX ix_ur_shop_customer;
-- (b) existing-customer lookup by phone (UdhaarService, find customer_ref by phone). Not partial: H2 has no partial indexes.
CREATE INDEX ix_ur_shop_phone_id ON udhaar_records (shop_id, customer_phone, id DESC);
-- (c) never read by application code; each audit row pays for both (about 80 B/row, ~45% more bytes per audit row).
DROP INDEX ix_audit_event;
DROP INDEX ix_audit_user;
-- NOT dropped: ix_shops_owner. H2 ties it to fk_shops_owner (DROP fails in the test profile) and it costs a few kB.
