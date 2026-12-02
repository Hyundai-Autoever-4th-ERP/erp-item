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

JDK 25와 PostgreSQL을 사용한다. 로컬 Auth와 같은 `JWT_SECRET`을 실행 환경에 설정한 뒤 앱을 시작한다. 키는 UTF-8 기준 32바이트 이상이어야 한다. 테스트는 전용 키를 사용한다.

```sh
docker compose up -d
./gradlew test
./gradlew bootRun
```

Auth의 `POST /api/auth/login` 응답에서 `accessToken`을 복사해 [로컬 Swagger](http://localhost:8082/swagger-ui/index.html)의 **Authorize**에 입력한다. 서명, 만료 시각, `tokenType=ACCESS`와 사번(`sub`)을 검사한다.
