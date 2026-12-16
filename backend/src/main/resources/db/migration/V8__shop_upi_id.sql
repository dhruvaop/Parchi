-- Display-only Merchant UPI id. ParchiFlow does not create or reconcile a payment from this value.
ALTER TABLE shops ADD COLUMN upi_id VARCHAR(321);
