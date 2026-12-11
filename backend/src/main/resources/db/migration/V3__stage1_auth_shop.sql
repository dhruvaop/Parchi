-- Stage 1: solo shopkeeper accounts may register with phone OR email.
ALTER TABLE users ALTER COLUMN phone DROP NOT NULL;
ALTER TABLE users ADD CONSTRAINT ck_users_contact CHECK (phone IS NOT NULL OR email IS NOT NULL);

-- Solo MVP: exactly one shop per owner.
CREATE UNIQUE INDEX ux_shops_owner ON shops (owner_user_id);

ALTER TABLE shops ADD COLUMN default_language VARCHAR(10) NOT NULL DEFAULT 'en';
ALTER TABLE shops ADD CONSTRAINT ck_shops_lang CHECK (default_language IN
    ('en','hinglish','hi','bn','mr','ta','te','gu','kn','ml','pa','or'));
