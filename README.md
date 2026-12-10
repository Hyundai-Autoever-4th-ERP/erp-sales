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
