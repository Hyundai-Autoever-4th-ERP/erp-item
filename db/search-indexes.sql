-- 부품 DB 소유자가 트랜잭션 밖에서 한 번 적용한다.
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE INDEX CONCURRENTLY IF NOT EXISTS items_sku_trgm_idx ON items USING gin (lower(sku) gin_trgm_ops);
CREATE INDEX CONCURRENTLY IF NOT EXISTS items_name_trgm_idx ON items USING gin (lower(name) gin_trgm_ops);
ANALYZE items;
