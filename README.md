# 현대파츠 ERP · 부품

SKU를 기준으로 부품 마스터와 현재 단가를 관리한다. 본사 사용자가 부품을 등록하고 가격이나 활성 상태를 변경하면, 지점 사용자는 같은 SKU로 변경된 정보를 조회할 수 있다.

## API

| 메서드 | 경로 | 기능 | 권한 |
| --- | --- | --- | --- |
| GET | `/api/v1/items` | SKU·이름 검색(`q`), 분류·활성 여부 필터, 목록 페이징 | 로그인 사용자 |
| GET | `/api/v1/items/{sku}` | 비활성 부품을 포함한 상세 정보와 현재 단가 조회 | 로그인 사용자 |
| POST | `/api/v1/items` | 부품 등록. 성공 시 201과 상세 경로(`Location`) 반환 | 본사·관리자 |
| PATCH | `/api/v1/items/{sku}` | 이름·분류·안전재고·단가·활성 여부 부분 수정 | 본사·관리자 |

등록·수정은 JWT의 `role`이 `HQ_STAFF`, `HQ_MANAGER`, `ADMIN`인 경우에 허용한다. 중복 SKU 등록은 409, 존재하지 않는 SKU 조회는 404를 반환한다.

## 로컬 실행과 Swagger

JDK 25와 PostgreSQL을 사용한다. 외부 요청은 Gateway에서 액세스 토큰 검증을 거친다. 서비스는 Gateway 또는 구성된 내부 서비스의 TCP 연결을 신뢰하고 원본 ACCESS 토큰의 사번과 역할로 업무 권한을 판단한다. 서비스 자체에는 JWT 서명 키가 필요하지 않다.

`GATEWAY_PEER`의 기본값은 `gateway`이고, 직접 호출을 허용하는 `TRUSTED_SERVICE_PEERS`의 기본값은 `erp-sales,erp-procurement,erp-inventory`이다. 빈 목록이면 Gateway만 허용한다. 허용된 호출 서비스는 이미 인증된 요청의 토큰만 전달해야 한다. 로컬에서 Gateway와 서비스를 같은 호스트에서 실행할 때만 Gateway 주소를 `127.0.0.1`로 설정한다.

```sh
docker compose up -d
./gradlew test
GATEWAY_PEER=127.0.0.1 ./gradlew bootRun
```

Auth의 `POST /api/auth/login` 응답에서 `accessToken`을 복사해 [로컬 Swagger](http://localhost:8080/swagger-ui/index.html)의 **Authorize**에 입력한다. Gateway가 서명·만료를 검증한다. 도메인 서비스는 전달된 사번과 역할을 사용한다.

## API 응답 형식

성공 시 기존 응답은 `data`에 들어간다. 목록은 `data.content`와 같은 객체 안의 페이지 정보로 읽는다.

```json
{"success":true,"data":{"content":[],"page":0,"size":20,"totalElements":0,"totalPages":0},"error":null}
```

실패 시 HTTP 상태 코드를 유지하며 오류는 `error.code`와 `error.message`로 읽는다.

```json
{"success":false,"data":null,"error":{"code":"UNAUTHORIZED","message":"유효한 액세스 토큰이 필요합니다."}}
```

## SKU 상세 조회 캐시

단일 개발 인스턴스에서 SKU 상세 조회 결과를 Caffeine에 최대 4,096건, 1분간 보관한다. 같은 SKU를 반복 조회하면 최초 한 번만 DB를 읽는다. 등록 전 404는 저장하지 않고, 수정이 성공하면 해당 SKU를 비워 다음 조회에 변경된 단가·활성 상태를 반영한다. 목록과 검색은 DB에서 조회한다. 인스턴스를 여러 대 운영하면 다른 인스턴스의 캐시는 만료까지 이전 값일 수 있어 공유 캐시 또는 인스턴스 간 무효화가 필요하다.

## 부품 기준정보

아래 경로는 모두 `/api/v1/items`로 시작한다. 조회와 수량 환산은 로그인 사용자가 이용하며, 등록과 변경은 부품 등록과 같은 본사·관리자 권한을 사용한다.

| 메서드 | 추가 경로 | 요청과 결과 |
| --- | --- | --- |
| GET / PUT | `/catalog/categories` | GET은 분류마다 `path`, `parentPath`, `name`을 반환한다. PUT에 `{"path":"엔진/오일/합성유"}`를 보내면 상위 분류도 트리에 표시된다. |
| GET / POST | `/catalog/manufacturers` | 제조사 목록 조회 또는 `{"name":"제조사명"}` 등록. 등록 시 ID를 반환한다. |
| GET / POST | `/catalog/vehicle-models` | 차종 목록 조회 또는 `{"name":"차종명"}` 등록. 필요한 경우 세대·연식까지 이름에 넣어 구별한다. |
| GET / PUT | `/{sku}/catalog-details` | GET으로 제조사·호환 차종·기준 단위·환산 계수를 확인한다. PUT은 `{"manufacturerId":1,"vehicleModelIds":[2,3]}`처럼 제조사와 차종 전체를 교체한다. 제조사 해제는 null, 차종 전체 해제는 빈 배열을 보낸다. |
| PUT | `/{sku}/unit-conversions` | `{"unit":"BOX","baseQuantity":20}`은 해당 SKU의 1박스가 기준 단위 20개임을 뜻한다. 같은 단위를 다시 보내면 계수를 변경한다. |
| GET | `/{sku}/unit-conversions?from=BOX&to=EA&quantity=2` | 위 설정에서 `convertedQuantity`는 40이다. 역방향·등록 단위 간 환산도 지원한다. 결과는 소수점 8자리에서 표시하고 9번째 자리에서 반올림한다. |
| GET | `/{sku}/price-history?page=0&size=20` | 최신 변경부터 `oldPrice`, `newPrice`, `changedAt`을 반환한다. 가격이 실제로 변경될 때만 기록한다. 최대 페이지 크기는 100이다. |

기존 부품의 `category` 값과 직접 등록한 분류를 합쳐 트리를 구성한다. 부품 등록·수정 시 `category`에 전체 경로를 넣어 분류를 지정한다. 목록에서 `category=엔진`은 정확히 일치하는 부품을, `category=엔진&includeDescendants=true`는 엔진/오일 등 하위 분류까지 조회한다.

단위 환산 기준은 SKU마다 따로 등록한다. kg↔L처럼 밀도가 필요한 경우도 해당 부품의 실제 환산 계수가 있어야 한다. 가격 이력은 이 기능 적용 이후의 단가 변경부터 쌓인다.

기존 DB에서 Spring SQL 자동 초기화를 끈 환경은 새 버전 실행 전에 부품 DB 소유자 권한으로 `src/main/resources/master.sql`을 한 번 적용한다. 같은 스크립트를 여러 번 실행해도 기존 부품과 변경 이력은 유지된다.

## SKU 일괄 조회

Sales 등 허용된 서비스는 원래 사용자의 Bearer 토큰을 전달해 `http://erp-item:8082/api/v1/items?skus=A,B`를 직접 호출할 수 있다.

`GET /api/v1/items?skus=ENG-OIL-5W30-1L,ENG-OIL-5W30-4L`은 요청한 SKU와 대소문자까지 일치하는 부품을 한 번에 조회합니다. 결과는 기존 목록과 같은 `data.content`에 SKU 오름차순으로 담깁니다. 미등록 SKU는 생략하고 중복 SKU는 한 번만 반환합니다.

한 요청에 쉼표로 구분한 SKU 1~100개를 전달할 수 있습니다. 빈 항목은 400입니다. 기존 검색·분류·활성 필터 및 페이지 지정과 함께 사용할 수 있습니다. 기본 페이지 크기는 일괄 조회 시 100, 일반 목록은 20입니다. 쉼표가 포함된 SKU는 기존 상세 조회를 사용합니다.
