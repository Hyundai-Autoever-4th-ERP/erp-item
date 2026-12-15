#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
baseline=4454cb790be6620fd15d045ab6aa297744c5dc7a
git cat-file -e "$baseline^{commit}"
tmp=$(mktemp -d)
db=
cleanup() {
    if [[ -n "$db" ]]; then docker rm -fv "$db" >/dev/null 2>&1 || true; fi
    rm -rf "$tmp"
}
trap cleanup EXIT

# 두 버전에 같은 테스트 코드를 넣고 별도 경로에서 실행한다.
mkdir "$tmp/before" "$tmp/after"
git archive "$baseline" | tar -x -C "$tmp/before"
git archive HEAD | tar -x -C "$tmp/after"
test_file=src/test/java/erp/item/integration/ItemSearchBenchmarkTest.java
cp "$tmp/after/$test_file" "$tmp/before/$test_file"

db=$(docker run -d --rm -p 127.0.0.1::5432 -e POSTGRES_PASSWORD="$(openssl rand -hex 24)" postgres:17)
for i in {1..60}; do
    if docker exec "$db" pg_isready -h 127.0.0.1 -U postgres >/dev/null; then break; fi
    sleep 1
done
port=$(docker port "$db" 5432/tcp | awk -F: '{print $NF}')
export SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:${port:?}/item_benchmark"
export SPRING_DATASOURCE_USERNAME=item_app
SPRING_DATASOURCE_PASSWORD=$(openssl rand -hex 24)
export SPRING_DATASOURCE_PASSWORD
docker exec -i "$db" psql -X -v ON_ERROR_STOP=1 -U postgres <<SQL
CREATE ROLE item_app LOGIN PASSWORD '$SPRING_DATASOURCE_PASSWORD';
CREATE DATABASE item_benchmark OWNER item_app;
SQL

query() {
    docker exec -i "$db" psql -X -v ON_ERROR_STOP=1 -U item_app -d item_benchmark "$@"
}
measure() (
    cd "$tmp/$1"
    ITEM_SEARCH_BENCHMARK=true ./gradlew test --tests '*ItemSearchBenchmarkTest' --rerun-tasks --max-workers=2
    grep 'ITEM_SEARCH ' build/test-results/test/TEST-erp.item.integration.ItemSearchBenchmarkTest.xml
)

query < "$tmp/before/src/main/resources/master.sql"
query < "$tmp/after/benchmark/fixtures.sql"
echo '1. 기존 4454cb7'
query -v baseline=1 < "$tmp/after/benchmark/explain.sql"
measure before
echo '2. 현재 HEAD, 검색 인덱스 적용 전'
query -v baseline=1 < "$tmp/after/benchmark/explain.sql"
measure after
echo '3. 현재 HEAD, 검색 인덱스 적용 후'
query < "$tmp/after/db/search-indexes.sql"
query < "$tmp/after/benchmark/explain.sql"
measure after
