-- Human parchi number, unique per shop. New rows and this backfill use the Asia/Kolkata calendar day.
ALTER TABLE parchi_orders ADD COLUMN parchi_ref VARCHAR(24);

UPDATE parchi_orders AS p
SET parchi_ref = (
    SELECT 'PF-'
        || CAST(CAST(EXTRACT(YEAR FROM (o.created_at AT TIME ZONE 'Asia/Kolkata')) AS INT) AS VARCHAR)
        || LPAD(CAST(CAST(EXTRACT(MONTH FROM (o.created_at AT TIME ZONE 'Asia/Kolkata')) AS INT) AS VARCHAR), 2, '0')
        || LPAD(CAST(CAST(EXTRACT(DAY FROM (o.created_at AT TIME ZONE 'Asia/Kolkata')) AS INT) AS VARCHAR), 2, '0')
        || '-'
        || LPAD(CAST(s.rn AS VARCHAR), 3, '0')
    FROM parchi_orders o
    JOIN (
        SELECT id, ROW_NUMBER() OVER (
            PARTITION BY shop_id, CAST(created_at AT TIME ZONE 'Asia/Kolkata' AS DATE)
            ORDER BY id
        ) AS rn
        FROM parchi_orders
    ) s ON s.id = o.id
    WHERE o.id = p.id
);

ALTER TABLE parchi_orders ALTER COLUMN parchi_ref SET NOT NULL;
CREATE UNIQUE INDEX ux_po_shop_ref ON parchi_orders (shop_id, parchi_ref);
