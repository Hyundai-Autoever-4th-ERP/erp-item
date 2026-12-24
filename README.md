# 현대파츠 ERP · 부품

## 서비스 소개

현대파츠 ERP에서 지점 직원이 주문할 부품을 찾고 본사 담당자가 단가와 사용 여부를 관리하는 서비스입니다. 판매·구매·재고 서비스도 같은 품번(SKU)으로 부품 정보를 조회합니다.

[ERP 화면](https://erp-frontend-pi-gray.vercel.app) · [통합 Swagger](https://cog-erp.duckdns.org/swagger-ui/index.html) · [부품 API 명세](https://cog-erp.duckdns.org/docs/item) · [인프라 위키](https://github.com/Hyundai-Autoever-4th-ERP/infra/wiki)

[작업별 파일 위치](#작업별-파일-위치) · [API 사용 방법](#api-사용-방법) · [성능 비교](#검색-성능과-검증-결과) · [로컬 실행](#로컬-개발-환경) · [장애 확인](#모니터링과-장애-대응)

## 작업별 파일 위치

| 작업 | 구현 | 검증 |
| --- | --- | --- |
| 부품 조회·등록·수정 | [입력값 검증](src/main/java/erp/item/service/ItemService.java) · [검색과 저장](src/main/java/erp/item/repository/ItemRepository.java) | [품번 발급과 조회 조건](src/test/java/erp/item/integration/ItemApiIntegrationTest.java) |
| 기준정보 관리 | [분류·제조사·호환 차종·단위 환산](src/main/java/erp/item/service/CatalogService.java) | [분류 경로와 단위 환산](src/test/java/erp/item/integration/ItemCatalogIntegrationTest.java) |
| 단가 변경과 이력 조회 | [이력 저장](src/main/java/erp/item/repository/ItemRepository.java) · [이력 조회](src/main/java/erp/item/repository/CatalogRepository.java) | [동시 변경과 역할별 조회 범위](src/test/java/erp/item/integration/ItemPriceHistoryTest.java) |
| API 접근과 요청 추적 | [권한 설정](src/main/java/erp/item/config/ItemSecurity.java) · [요청 로그](src/main/java/erp/item/config/RequestTraceFilter.java) · [Swagger 명세](src/main/java/erp/item/controller/docs/) | [접근 권한·로그·API 명세](src/test/java/erp/item/integration/ItemAccessTest.java) |
| 검색 성능 비교 | [검색 인덱스](db/search-indexes.sql) · [실행 스크립트](benchmark/run.sh) | [10만 건 검색 실험](src/test/java/erp/item/integration/ItemSearchBenchmarkTest.java) |

## 주요 기능과 권한

| 업무 | 로그인한 직원 | 본사 담당자·본사 관리자·관리자 |
| --- | --- | --- |
| 부품 조회 | 품번·이름 검색, 상세 조회, 여러 품번 일괄 조회 | 동일 |
| 기준정보 | 분류, 제조사, 호환 차종, 단위 환산 조회 | 등록 및 변경 가능 |
| 단가 이력 | 변경 전후 금액과 변경 시각 확인 | 변경자 사번과 사유도 확인 |
| 부품 관리 | 조회만 가능 | 신규 등록, 단가·안전재고 변경, 사용 중단 |

등록·수정과 단가 변경자 조회 권한은 `HQ_STAFF`, `HQ_MANAGER`, `ADMIN`에 있습니다. 과거 이력에 사번이나 사유가 없으면 해당 필드는 생략합니다.

## 서비스 연동 구조

```mermaid
flowchart TD
    web["ERP 화면 · 통합 Swagger"] -->|"GET /api/items"| gw["API Gateway"]
    gw -->|"토큰 검증 후 경로 변환"| router["내부 Nginx"]
    router -->|"GET /api/v1/items"| item["Item · 부품"]
    services["판매 · 구매 · 재고"] -->|"직원 토큰과 품번 목록"| router
    item --> db[("PostgreSQL · 부품과 단가 이력")]
```

개발 서버와 통합 Swagger에서는 `/api/items`를 사용합니다. Gateway가 이를 서비스 경로인 `/api/v1/items`로 바꿉니다. 기존 클라이언트의 `/api/v1/items` 요청도 지원합니다.

판매 서비스는 요청서에 담긴 품번을 모아 직원의 Bearer 토큰과 함께 한 번에 조회합니다. 개발 서버에서 아래 주소의 `erp-item`은 내부 Nginx의 별칭입니다. 판매·구매·재고 서비스가 이 경로로 부품을 조회합니다.

```http
GET /api/v1/items?skus=ENG-OIL-5W30-1L,ENG-OIL-5W30-4L HTTP/1.1
Host: erp-item:8082
Authorization: Bearer <직원 액세스 토큰>
```

응답의 `data.content`는 품번 오름차순입니다. 중복 품번은 한 번만 반환하고 미등록 품번은 생략합니다. 주문 항목과 연결할 때는 **품번으로 대조**합니다.

## 부품 관리와 단가 변경 규칙

- **등록**할 때 이름(`name`), 분류(`category`), 기준 단위(`unit`), 안전재고(`safetyStock`), 단가(`unitPrice`)를 입력합니다. 안전재고는 0 이상의 정수이며 단가는 0 이상입니다.
- **품번**을 생략하면 자동 발급합니다. 직접 입력할 때는 [품번 규칙](docs/item-changes.md)에 따라 앞뒤 공백, 쉼표, 슬래시 등을 제외합니다. 등록 후에는 품번과 기준 단위를 변경할 수 없습니다.
- **분류**는 `엔진/오일`처럼 500자 이내로 입력합니다. 부품 등록·수정과 분류 등록 모두 빈 구간이나 각 구간의 양끝 공백을 허용하지 않습니다.
- **사용 중단**은 `active=false`로 처리합니다. 기존 주문에서 품번으로 상세 정보를 계속 확인할 수 있습니다. 다른 배포 슬롯에서 변경한 단가와 상태도 바로 반영하도록 상세 조회마다 DB를 읽습니다.

### 단가를 변경하고 이력 확인하기

본사 담당자가 `PATCH /api/items/{sku}`에 아래 본문을 보냅니다.

```json
{
  "unitPrice": 9200,
  "priceChangeReason": "매입 단가 조정"
}
```

단가가 바뀌면 부품 수정과 이력 저장을 한 트랜잭션에서 처리합니다. 9,200원을 9,200.00원으로 다시 저장하거나 사용 여부만 변경하면 이력이 늘지 않습니다.

`GET /api/items/{sku}/price-history`에서 최근 변경부터 확인합니다. 변경자 사번은 로그인 정보에서 가져옵니다. 선택 항목인 `priceChangeReason`은 단가와 함께 200자 이내로 입력합니다. 공백뿐인 사유, 사유만 보낸 요청, 직접 지정한 `changedBy`는 `400`입니다. [품번과 단가 변경 규칙](docs/item-changes.md)

## API 사용 방법

[통합 Swagger](https://cog-erp.duckdns.org/swagger-ui/index.html)에서 Auth의 `POST /api/auth/login`을 실행합니다. 응답의 `data.accessToken`을 복사해 부품 명세의 **Authorize**에 입력합니다.

| 작업 | 메서드와 공개 경로 | 확인할 내용 |
| --- | --- | --- |
| 목록 | `GET /api/items` | `active=true`로 사용 중인 부품만 조회합니다. 생략하면 사용 중단 부품도 포함합니다. |
| 상세 | `GET /api/items/{sku}` | 미등록 품번은 `404`입니다. |
| 등록 | `POST /api/items` | 성공하면 `201`과 상세 주소(`Location`), 중복 품번이면 `409`를 반환합니다. |
| 수정 | `PATCH /api/items/{sku}` | 이름·분류·안전재고·단가·사용 여부 중 바꿀 항목만 보냅니다. |
| 단가 이력 | `GET /api/items/{sku}/price-history` | `data` 배열에서 변경 전후 금액을 확인합니다. |

### 부품 검색

| 검색 목적 | 요청 예시 |
| --- | --- |
| 사용 중인 부품을 품번이나 이름 일부로 검색 | `GET /api/items?q=oil&active=true` |
| 하위 분류까지 포함 | `GET /api/items?category=엔진&includeDescendants=true` |
| 여러 품번을 정확히 지정 | `GET /api/items?skus=ENG-OIL-5W30-1L,ENG-OIL-5W30-4L` |

`q`는 대소문자를 구분하지 않습니다. `skus`는 각 항목의 양끝 공백을 제거한 뒤 대소문자까지 비교합니다. 중복을 제거하기 전 기준으로 1~100개를 받으며 빈 항목이 있으면 `400`입니다. 다른 검색 조건을 함께 보내면 모두 적용합니다.

`page`는 0부터 시작합니다. `size`는 1~100이며 기본값은 일반 목록 20개, `skus` 지정 시 100개입니다.

#### 주문 내역에 여러 부품을 표시할 때

주문에 같은 품번이 여러 번 등장해도 `skus`로 한 번에 조회할 수 있습니다. 예를 들어 아래 요청에서 두 품번이 모두 등록돼 있다면 `data.content`에는 `1L`와 `4L` 부품이 한 번씩, 품번 오름차순으로 들어갑니다.

```http
GET /api/items?skus=ENG-OIL-5W30-4L,ENG-OIL-5W30-1L,ENG-OIL-5W30-4L
```

주문 행과 응답은 **품번(`sku`)으로 연결**합니다. 미등록 품번은 결과에서 빠지고, 사용을 중단한 부품은 `active`를 생략해야 활성 부품과 함께 조회할 수 있습니다. [일괄 조회·정렬·페이지 처리 예시](src/test/java/erp/item/integration/ItemApiIntegrationTest.java)

<details>
<summary>분류·제조사·호환 차종·단위 환산 API</summary>

| 작업 | 조회 | 등록·변경 |
| --- | --- | --- |
| 분류 트리 | `GET /api/items/catalog/categories` | `PUT /api/items/catalog/categories` |
| 제조사 | `GET /api/items/catalog/manufacturers` | `POST /api/items/catalog/manufacturers` |
| 차종 | `GET /api/items/catalog/vehicle-models` | `POST /api/items/catalog/vehicle-models` |
| 제조사와 호환 차종 연결 | `GET /api/items/{sku}/catalog-details` | `PUT /api/items/{sku}/catalog-details` |
| 단위 환산 | `GET /api/items/{sku}/unit-conversions` | `PUT /api/items/{sku}/unit-conversions` |

기준 단위와 추가 단위는 앞뒤 공백을 제거해 저장합니다. `" EA "`와 `"EA"`는 같은 단위이므로 둘 사이에 환산 계수를 등록할 수 없습니다.

단위 환산에는 `from`, `to`, `quantity`가 필요합니다. 예를 들어 기준 단위가 `EA`인 품번에 `PUT`으로 `{"unit":"BOX","baseQuantity":10}`을 등록하면 `GET /api/items/{sku}/unit-conversions?from=BOX&to=EA&quantity=2`로 2박스가 20개인지 확인할 수 있습니다.

`PUT`으로 제조사와 호환 차종을 변경하면 **기존 연결 전체를 교체합니다**. 먼저 조회한 뒤 유지할 ID도 함께 보냅니다. `manufacturerId`를 생략하거나 `null`로 보내면 제조사 연결이 해제됩니다. `vehicleModelIds`는 필수이고 빈 배열(`[]`)을 보내면 호환 차종이 모두 해제됩니다.

</details>

## 검색 성능과 검증 결과

2026년 12월 21일 [AWS 교차 검증](https://github.com/Hyundai-Autoever-4th-ERP/infra/wiki/business-load-test-results)에서는 같은 환경에서 최초·최종 버전을 번갈아 세 번씩 실행했습니다. 매회 본사 50명과 지점 200명이 10분간 접속을 유지했습니다. p95는 요청의 95%가 이 시간 안에 끝났다는 뜻입니다. 표에는 각 버전의 세 회차 중앙값을 표시했습니다.

| 측정 구간 | 최초 | 최종 |
| --- | ---: | ---: |
| 부품 목록 API p95 | 17.80ms | 13.82ms |
| 브라우저에서 부품 목록이 표시되기까지의 p95 | 478.19ms | 540.44ms |

API 응답 시간은 22.3% 줄었지만 화면 표시 시간은 13.0% 늘었습니다. 다른 화면과 시작 시각이 겹칠 때 500ms를 넘는 사례가 많았고 API 요청 전 대기도 길어졌습니다. 브라우저 자원 경쟁이 원인인지는 추가 확인이 필요합니다. [화면 지연 구간 분석](https://github.com/Hyundai-Autoever-4th-ERP/infra/wiki/business-load-test-results#부품-api는-빨라졌는데-화면은-왜-더-걸렸을까)

<details>
<summary>로컬에서 부품 10만 건을 추가해 검색 인덱스를 비교한 결과</summary>

기본 42건에 부품 10만 건을 추가하고 Gateway를 거치지 않고 요청을 한 건씩 보냈습니다. 조건별로 10회 예열한 뒤 40회 측정한 p95입니다.

| 조회 조건 | 기존 코드 | 변경 후 인덱스 설치 전 | 설치 후 |
| --- | ---: | ---: | ---: |
| 품번 일부 | 59.05ms | 38.87ms | 5.56ms |
| 이름 일부 | 30.89ms | 30.35ms | 4.79ms |
| 품번 100개 일괄 | 4.92ms | 3.84ms | 5.48ms |

부분 검색은 빨라졌지만 품번 일괄 조회는 기존보다 0.56ms 길어졌습니다. [10만 건 검색 실험과 재현 방법](benchmark/README.md)

[검색 인덱스 SQL](db/search-indexes.sql)은 DB 소유자 권한으로 트랜잭션 밖에서 적용합니다. 적용 후에는 부품 서비스를 재시작합니다. 기동 시 품번과 이름의 GIN 인덱스가 모두 유효하면 연속된 글자나 숫자가 3개 이상인 검색어에 인덱스를 활용할 수 있습니다. [검색 쿼리](src/main/java/erp/item/repository/ItemRepository.java)

</details>

## 로컬 개발 환경

JDK 25와 Docker Compose를 사용합니다. `erp-item` 루트에서 PostgreSQL 17(`localhost:15432`, `item_db`)을 시작합니다. 테스트에서 데이터를 변경하므로 DB 설정이 로컬을 가리키는지 먼저 확인합니다.

```sh
docker compose up -d
docker compose exec -T postgres pg_isready -h 127.0.0.1 -p 5432 -U item_app -d item_db
```

초기화 중이라면 잠시 후 두 번째 명령을 다시 실행합니다. `accepting connections`가 나오면 테스트를 실행하고 부품 서비스를 시작합니다.

```sh
./gradlew test
SERVER_ADDRESS=127.0.0.1 GATEWAY_PEER=127.0.0.1 ./gradlew bootRun
```

다른 터미널에서 `curl -fsS http://127.0.0.1:8082/actuator/health`로 `UP`을 확인합니다. 직원 API를 호출하려면 인증 서비스와 Gateway도 실행합니다.

<details>
<summary>로컬에서 로그인하고 부품 API 호출하기</summary>

Auth와 Gateway를 같은 PC에서 실행하는 예시입니다. 두 서비스의 터미널에 같은 로컬 전용 `JWT_SECRET`(32바이트 이상)을 설정합니다. 키는 한 번만 생성하고 저장소에는 남기지 않습니다.

1. [erp-auth](https://github.com/Hyundai-Autoever-4th-ERP/erp-auth)에서 `docker compose up -d`로 PostgreSQL과 Redis를 띄우고 `./gradlew bootRun`으로 Auth(`8081`)를 실행합니다.
2. [infra](https://github.com/Hyundai-Autoever-4th-ERP/infra) 루트에서 다음 명령으로 Gateway(`8080`)를 실행합니다. 이 예시에서는 부품 서비스가 같은 호스트의 `127.0.0.1`에서 온 직원 요청을 신뢰하므로 Gateway도 호스트에서 실행합니다.

```sh
ITEM_SERVICE_URL=http://127.0.0.1:8082 ./gradlew :api-gateway:bootRun
```

비밀번호 변경을 마친 로컬 계정으로 `POST http://127.0.0.1:8080/api/auth/login`을 호출합니다. 발급받은 액세스 토큰을 `ACCESS_TOKEN`에 설정한 뒤 아래 요청으로 `data.content`를 확인합니다.

```sh
curl -fsS -H "Authorization: Bearer $ACCESS_TOKEN" \
  "http://127.0.0.1:8080/api/items?size=20"
```

</details>

### 개발 서버 배포 확인

[서비스 파이프라인](Jenkinsfile)은 배포 대상이 설정된 경우 `main` 빌드 성공 후 개발 서버에 배포합니다. [배포 검사](https://github.com/Hyundai-Autoever-4th-ERP/infra/blob/main/deploy/check-dev-api.sh)에서 부품 API 명세와 목록 조회(`GET /api/items?size=1`)를 확인합니다. 실패했다면 재실행 전에 [배포와 복구 절차](https://github.com/Hyundai-Autoever-4th-ERP/infra#배포와-복구)에서 마지막 로그에 해당하는 단계를 찾습니다.

## 모니터링과 장애 대응

응답의 `X-Request-Id`로 [Gateway 로그](https://cog-monitor.duckdns.org/d/erp-logs)를 검색합니다. `upstreamUs=-1`이면 Gateway가 부품 서비스에 전달하기 전에 응답한 요청입니다.

| 증상 | 먼저 확인할 내용 |
| --- | --- |
| 로그인 후 `401` | Gateway를 통과했다면 부품 로그의 `reason`을 확인합니다. `untrusted_peer`는 호출자 주소, `expired`는 토큰 만료를 뜻합니다. [인증 오류 확인 방법](https://github.com/Hyundai-Autoever-4th-ERP/infra/wiki/item-auth-token) |
| 등록이나 수정 시 `403` | 로그인한 직원의 역할과 응답의 오류 코드를 확인합니다. |
| 주문 화면에서 부품이 누락됨 | `active` 필터와 품번 대소문자를 확인한 뒤 품번 상세를 조회합니다. |
| 목록 응답이 느림 | [API 응답 시간](https://cog-monitor.duckdns.org/d/erp-api)과 부품 로그의 `repositoryUs`를 대조합니다. 이 값에는 트랜잭션 처리와 조회 결과 변환도 포함됩니다. |

<details>
<summary>내부 Prometheus 수집 설정</summary>

기본 설정에서는 지표 경로가 닫혀 있습니다. 수집 환경에서만 Actuator 노출 목록에 `prometheus`를 추가하고 `ERP_METRICS_KEY`에 32자 이상의 무작위 값을 설정합니다. 수집기는 `GET /actuator/prometheus` 요청의 `X-Metrics-Key` 헤더에 같은 값을 보냅니다. 이 경로는 외부 Gateway에 공개하지 않습니다.

</details>
