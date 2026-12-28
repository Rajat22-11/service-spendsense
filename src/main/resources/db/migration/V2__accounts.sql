-- Cash accounts have no digits, and every account can start from an opening balance.
ALTER TABLE account ALTER COLUMN last4 DROP NOT NULL;
ALTER TABLE account ADD COLUMN opening_balance NUMERIC(14, 2) NOT NULL DEFAULT 0;
ALTER TABLE account ADD COLUMN opening_date DATE;
-- The unique constraint of V1 does not compare nulls.
CREATE UNIQUE INDEX account_without_digits_key ON account (user_id, bank, instrument) WHERE last4 IS NULL;
