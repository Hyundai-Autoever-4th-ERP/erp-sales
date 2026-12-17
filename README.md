# ERP Sales

## 로컬 실행

JDK 25와 Docker가 필요합니다. 클론한 저장소에서 커밋 훅을 한 번 설정하세요.

```sh
git config --local core.hooksPath .githooks
```

로컬 DB를 켜고 앱을 실행하세요.

```sh
docker compose up -d
./gradlew bootRun
```

IntelliJ에서는 프로젝트 SDK와 Gradle JVM을 25로 설정하고 `SalesApplication`을 실행합니다. Windows 터미널에서는 `.\gradlew.bat bootRun`을 사용합니다.

- 상태 확인 [Actuator Health](http://localhost:8085/actuator/health)
- API 문서 [Swagger UI](http://localhost:8085/swagger-ui/index.html)
- 테스트는 로컬 DB를 실행한 상태에서 `./gradlew test`로 확인합니다.

## 다른 서비스 연동

| 서비스 | 쓰는 곳 | 주소 환경변수 (기본값) |
| --- | --- | --- |
| Item | 요청서 작성·초안 수정 때 부품명·단위·단가 스냅샷 | `ITEM_SERVICE_URL` (`http://erp-item:8082`) |
| Inventory | 승인 때 공급 본사 창고 조회·재고 예약, 출고 때 예약 확정(본사 재고 차감) | `INVENTORY_SERVICE_URL` (`http://erp-inventory:8083`) |

- `local`·`test` 프로필은 실제 서비스를 부르지 않고 고정 응답(`FixedItemClient`, `FixedInventoryClient`)을 씁니다.
- 상태 흐름: `REQUESTED` → 승인 시작 `APPROVING` → 예약 성공 `APPROVED` → 출고 `SHIPPED` → 지점 도착 `RECEIVED`
- 승인 중 재고 처리 결과를 받지 못하면 `APPROVING`으로 남습니다. 지점 취소·본사 반려가 막히고, 본사가 다시 승인하면 같은 예약으로 승인됩니다.
- `SalesOrderApproveIntegrationTest`는 승인을 여러 트랜잭션으로 나눠 확인하므로 롤백하지 않습니다. 로컬 DB에 `SO-APV-`로 시작하는 요청서를 만들고 테스트 앞뒤로 지웁니다.

## 팀 개발 서버에서 확인하기

| 확인할 내용 | 확인 방법 |
| --- | --- |
| 현재 공개된 판매 API | [통합 Swagger](https://cog-erp.duckdns.org/swagger-ui/index.html)에서 Sales를 선택하거나 [Sales OpenAPI 명세](https://cog-erp.duckdns.org/docs/sales)의 `paths`를 확인합니다. |
| 주문 목록 배포 확인 | 명세에 주문 목록 경로가 표시되면 조회 권한이 있는 직원으로 로그인해 `GET /api/v1/sales-orders?size=10`을 호출합니다. HTTP 200이고 `data.content`가 배열이면 빈 목록도 정상입니다. |

개발 DB와 배포 버전별 검증 결과는 [인프라 Wiki](https://github.com/Hyundai-Autoever-4th-ERP/infra/wiki/service-rollback#sales-개발-db와-주문-api)에서 확인할 수 있습니다.

## 로컬 DB 접속

| 접속 항목 | 값 |
| --- | --- |
| 주소 | `localhost:15435` |
| 데이터베이스 | `sales_db` |
| 사용자 | `sales_app` |
| 로컬 비밀번호 | `sales_local` |

`docker compose down`으로 종료해도 데이터는 볼륨에 남습니다.