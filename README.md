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

JDK 25와 PostgreSQL을 사용한다. 서비스는 요청의 Bearer 토큰을 Gateway에 전달하고, 검증된 사용자와 역할로 업무 권한을 판단한다. 로컬 Gateway의 기본 검증 주소는 `http://127.0.0.1:8080/internal/access-identity`이며 컨테이너에서는 `GATEWAY_IDENTITY_URL`로 내부 주소를 설정한다. 서비스 자체에는 JWT 서명 키가 필요하지 않다.

```sh
docker compose up -d
./gradlew test
./gradlew bootRun
```

Auth의 `POST /api/auth/login` 응답에서 `accessToken`을 복사해 [로컬 Swagger](http://localhost:8082/swagger-ui/index.html)의 **Authorize**에 입력한다. 서명, 만료 시각, `tokenType=ACCESS`와 사번(`sub`)을 검사한다.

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
