-- 기본 psql 호출은 현재 쿼리, -v baseline=1은 4454cb7의 검색 조건을 비교한다.
\if :{?baseline}
\set filter ' (strpos(lower(sku), lower(''bench-07777'')) > 0 OR strpos(lower(name), lower(''bench-07777'')) > 0)'
\else
\set filter ' (lower(sku) LIKE lower(''%bench-07777%'') ESCAPE ''!'' OR lower(name) LIKE lower(''%bench-07777%'') ESCAPE ''!'')'
\endif

EXPLAIN (ANALYZE, BUFFERS)
SELECT count(*) FROM items WHERE :filter;

EXPLAIN (ANALYZE, BUFFERS)
SELECT id, sku, name, category, unit, safety_stock, unit_price, active
FROM items WHERE :filter ORDER BY sku LIMIT 20 OFFSET 0;
