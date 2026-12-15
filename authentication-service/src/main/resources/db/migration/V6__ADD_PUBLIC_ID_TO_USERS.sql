ALTER TABLE users ADD COLUMN public_id UUID NOT NULL DEFAULT gen_random_uuid();

ALTER TABLE users ADD CONSTRAINT uk_users_public_id UNIQUE (public_id);
