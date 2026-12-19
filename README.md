# 현대파츠 ERP · 부품
[품번과 단가 변경 규칙](docs/item-changes.md) · [10만 건 검색 실험](benchmark/README.md)

품번(SKU)을 기준으로 부품의 현재 단가, 사용 여부, 호환 차종을 관리한다. 지점 직원은 판매 요청서에 넣을 부품을 조회하고, 본사 담당자는 부품을 등록하거나 단가를 변경한다.

[개발 서버 Swagger](https://cog-erp.duckdns.org/swagger-ui/index.html) · [Item API 명세](https://cog-erp.duckdns.org/docs/item)

개발 서버에서 직원 API를 시험하려면 Auth의 `POST /api/auth/login`으로 받은 `accessToken`을 통합 Swagger의 해당 서비스 **Authorize**에 입력한다.

## 부품 조회와 변경

모든 경로는 `/api/v1/items`로 시작한다. 로그인한 직원은 조회할 수 있고, 등록·수정은 `HQ_STAFF`, `HQ_MANAGER`, `ADMIN` 역할에 허용한다.

| 작업 | 메서드와 경로 | 동작 |
| --- | --- | --- |
| 목록 검색 | `GET /api/v1/items` | `q`로 품번·이름을 검색한다. 사용 중인 부품만 표시할 때는 `active=true`를 넣는다. |
| 품번 상세 | `GET /api/v1/items/{sku}` | 사용을 중단한 부품도 현재 단가와 상태를 조회할 수 있다. 미등록 품번은 404를 반환한다. |
| 부품 등록 | `POST /api/v1/items` | 성공하면 201과 상세 주소(`Location`)를 반환한다. 중복 품번은 409를 반환한다. |
| 부품 수정 | `PATCH /api/v1/items/{sku}` | 이름·분류·안전재고·단가·사용 여부 중 전달한 항목을 변경한다. |

### 신규 품번 입력 규칙

자동 발급을 원하면 등록 본문에서 `sku`를 생략한다. 직접 입력할 때 빈 문자열, 공백만 있는 값, 앞뒤 공백이나 쉼표가 들어간 값은 400으로 거절한다. 여러 품번을 한 번에 조회할 때 쉼표를 구분자로 사용하기 때문이다. 예를 들어 `AB,12`는 단일 품번으로 등록할 수 없다.

### Sales에서 여러 품번 조회하기

Sales는 판매 요청서의 품번들을 모아 **로그인한 직원의 Bearer 토큰**과 함께 내부 주소로 한 번에 조회한다. 기본 설정에서 직접 호출할 수 있는 서비스는 Sales·Procurement·Inventory다.

```http
GET http://erp-item:8082/api/v1/items?skus=ENG-OIL-5W30-1L,ENG-OIL-5W30-4L
```

`skus`는 대소문자를 구분하며 한 번에 1~100개를 받는다. 결과는 `data.content`에 품번 오름차순으로 담긴다. 중복은 한 번만 반환하고 미등록 품번은 생략한다. 기본 페이지 크기는 일반 목록 20개, 일괄 조회 100개다.

### 분류·차종·단위·가격 이력

아래 경로는 `/api/v1/items` 뒤에 붙인다.

| 기능 | 메서드와 경로 |
| --- | --- |
| 분류 트리 조회·등록 | `GET`, `PUT /catalog/categories` |
| 제조사·차종 조회·등록 | `GET`, `POST /catalog/manufacturers` 또는 `/catalog/vehicle-models` |
| 품번별 제조사·호환 차종 조회 및 연결 변경 | `GET`, `PUT /{sku}/catalog-details` |
| 단위 환산·환산 계수 등록 | `GET`, `PUT /{sku}/unit-conversions` |
| 단가 변경 이력 조회 | `GET /{sku}/price-history` |

하위 분류까지 검색할 때는 목록 요청에 `category`와 `includeDescendants=true`를 함께 넣는다. 단위 환산 계수는 품번별로 등록하며, 단가 이력은 가격이 바뀔 때마다 쌓인다.

## 로컬 실행

JDK 25와 Docker를 사용한다. 아래 명령은 PostgreSQL 17을 띄우고 테스트를 실행한 뒤, 같은 호스트의 로컬 Gateway를 통해 접속할 수 있도록 Item을 8082 포트에서 시작한다.

```sh
docker compose up -d
./gradlew test
SERVER_ADDRESS=127.0.0.1 GATEWAY_PEER=127.0.0.1 ./gradlew bootRun
```

개발 서버에서 401이 발생하면 요청 시각의 Item 로그에서 `reason`을 확인한다. `untrusted_peer`는 호출자 주소를, `expired`는 액세스 토큰 만료를 뜻한다. [인증 오류 확인 방법](https://github.com/Hyundai-Autoever-4th-ERP/infra/wiki/item-auth-token)

## 내부 지표 수집

기본 설정에서 Prometheus 수집 경로는 비활성 상태다. 전용 환경에서만 Actuator 노출 목록에 prometheus를 추가하고 32자 이상의 무작위 값으로 `ERP_METRICS_KEY`를 설정한다. 수집기는 `GET /actuator/prometheus`를 호출할 때 `X-Metrics-Key` 헤더에 같은 값을 보낸다. 외부 Gateway에 이 경로를 연결하지 않는다.
