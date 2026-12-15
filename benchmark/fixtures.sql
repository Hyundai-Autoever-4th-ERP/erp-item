-- 격리된 테스트 DB에서만 실행한다.
SELECT current_database() = 'item_benchmark' AS isolated \gset
\if :isolated
INSERT INTO items (sku, name, category, unit, safety_stock, unit_price, active)
SELECT 'BENCH-' || lpad(n::text, 6, '0'),
       CASE WHEN n % 1000 = 0 THEN '브레이크 패드 ' ELSE '일반 부품 ' END || n,
       '부품/' || (n % 80), 'EA', 0, n, n % 7 <> 0
FROM generate_series(1, 100000) AS n;
VACUUM ANALYZE items;
\else
\echo 'Use an isolated item_benchmark database.'
\quit
\endif
