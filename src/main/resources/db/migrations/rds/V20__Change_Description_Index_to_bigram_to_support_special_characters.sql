-- this migration improve search performance on transaction description for special characters
-- ie: & ' -
-- The index is available on RDS but not on the default postgres docker image
-- Therefore it's into a separate (rds) migration directory only deployed

DROP INDEX IF EXISTS idx_transaction_description_trgm;

CREATE EXTENSION IF NOT EXISTS pg_bigm;

CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_transaction_description_bigm
    ON transactions
        USING GIN (LOWER(description) gin_bigm_ops);