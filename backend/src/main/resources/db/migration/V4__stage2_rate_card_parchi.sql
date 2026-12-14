-- Stage 2: allow packet (PKT) as a rate-card base unit. Everything else Stage 2 needs already exists in V1.
ALTER TABLE rate_card_items DROP CONSTRAINT ck_rci_unit;
ALTER TABLE rate_card_items ADD CONSTRAINT ck_rci_unit CHECK (base_unit IN ('KG', 'G', 'L', 'ML', 'PCS', 'PKT'));
