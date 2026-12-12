package erp.sales.salesorder.docs;

import erp.sales.common.auth.AuthUser;
import erp.sales.common.auth.CurrentUser;
import erp.sales.common.auth.RequireRoles;
import erp.sales.common.auth.Role;
import erp.sales.common.response.ApiResult;
import erp.sales.common.response.PageResponse;
import erp.sales.salesorder.SalesOrderStatus;
import erp.sales.salesorder.dto.request.SalesOrderCancelRequest;
import erp.sales.salesorder.dto.request.SalesOrderCreateRequest;
import erp.sales.salesorder.dto.request.SalesOrderUpdateRequest;
import erp.sales.salesorder.dto.response.SalesOrderDetailResponse;
import erp.sales.salesorder.dto.response.SalesOrderKpiResponse;
import erp.sales.salesorder.dto.response.SalesOrderSummaryResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

// 지점 발주 요청서 API의 Swagger 문서 + URL 매핑 (컨트롤러는 이 인터페이스를 구현해서 로직만 가짐)
@Tag(name = "지점 발주 요청", description = "지점 발주 요청서(SO) 작성·조회 API")
@RequestMapping("/api/v1/sales-orders")
public interface SalesOrderApi {

    @Operation(summary = "지점 발주 요청서 작성", description = """
            지점에서 본사에 부족한 부품을 요청합니다. (화면 SO-05)

            **허용 역할**: BRANCH_MANAGER, BRANCH_STAFF

            **동작 규칙**
            - 작성하면 바로 본사에 제출된 상태(`REQUESTED`, 승인 대기)가 됩니다.
            - **요청 지점과 요청자는 로그인 사용자 정보로 정해집니다.** 요청 본문으로 받지 않습니다.
            - **도착 희망일**(`requestedDeliveryDate`)은 필수이며, 오늘(한국 시간)부터 60일 이후까지 고를 수 있습니다.
            - 품목은 SKU와 수량, 우선순위만 보냅니다. 부품명·단위·단가는 서버가 부품 정보에서 **지금 값**을 가져와 저장합니다.
            - 품목마다 **우선순위**(`priority`)를 `URGENT`(긴급) 또는 `NORMAL`(일반)로 고를 수 있습니다. 생략하면 `NORMAL`입니다.
              긴급 품목이 하나라도 있으면 응답의 `urgent`가 `true`입니다.
            - 품목은 1~100개, 수량은 1 이상의 정수, 같은 SKU는 한 줄로 합쳐서 보냅니다. SKU에는 쉼표(,)를 쓸 수 없습니다.
            - 요청 번호는 `SO-{연도}-{순번}`으로 자동 부여됩니다. (순번은 0001부터, 9999 다음은 10000)
            - 성공하면 `Location` 헤더에 새 요청서의 주소가 담깁니다.
            """)
    @ApiResponse(responseCode = "201", description = "작성 성공 (작성된 요청서 상세 반환)", useReturnTypeSchema = true,
            headers = @Header(name = "Location", description = "새 요청서 주소 (예: /api/v1/sales-orders/SO-2026-0001)",
                    schema = @Schema(type = "string")),
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(value = CREATE_RESPONSE)))
    @ApiResponse(responseCode = "400", description = """
            요청 값 오류
            - 필수값 누락 (`requestedDeliveryDate`, `lines`, 품목의 `sku`·`quantity`)
            - 도착 희망일이 오늘 이전이거나 60일 초과, 날짜 형식 오류
            - 품목 0개 또는 100개 초과, 수량 1 미만 또는 소수 (예: 1.9)
            - 우선순위가 `URGENT`·`NORMAL`이 아님
            - SKU에 쉼표 포함, 같은 SKU가 두 줄
            - 비고 500자 초과, JSON 형식 오류
            """,
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = INVALID_REQUEST)))
    @ApiResponse(responseCode = "404", description = "부품이 없음",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = ITEM_NOT_FOUND)))
    @ApiResponse(responseCode = "409", description = "거래 중단된 부품, 또는 동시 작성으로 요청 번호가 겹침 (다시 요청)",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = {
                            @ExampleObject(name = "거래 중단 부품", value = ITEM_INACTIVE),
                            @ExampleObject(name = "요청 번호 충돌", value = SALES_ORDER_NUMBER_CONFLICT)
                    }))
    @ApiResponse(responseCode = "503", description = "부품 서비스 장애·응답 지연으로 부품 정보를 불러오지 못함 (잠시 후 다시 요청)",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = ITEM_SERVICE_UNAVAILABLE)))
    @RequireRoles({Role.BRANCH_MANAGER, Role.BRANCH_STAFF})
    @PostMapping
    ResponseEntity<ApiResult<SalesOrderDetailResponse>> createSalesOrder(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SalesOrderCreateRequest.class),
                            examples = @ExampleObject(value = CREATE_REQUEST)))
            @Valid @RequestBody SalesOrderCreateRequest request);

    @Operation(summary = "지점 발주 요청서 목록 조회", description = """
            요청서 목록을 페이지 단위로 조회합니다. (화면 SO-01 본사, SO-04 지점)

            **허용 역할**: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF

            **동작 규칙**
            - 지점 사용자는 **자기 지점** 요청서만 조회합니다. `branchCode`를 보내도 무시합니다.
            - 본사·관리자는 전체 지점을 조회하고, `branchCode`로 한 지점만 거를 수 있습니다.
            - 모든 검색 조건은 선택입니다. 여러 개를 보내면 모두 만족하는 요청서만 조회합니다.
            - `status`는 여러 개를 보낼 수 있습니다. 예: `status=REQUESTED&status=APPROVED&status=SHIPPED`(진행 중) 생략하면 **거절(`REJECTED`)을 뺀** 전체이고, 거절 건은 `status=REJECTED`로 직접 골랐을 때만 조회합니다.
            - `from`, `to`는 요청일 기준이며 **둘 다 보내거나 둘 다 생략**합니다. 두 날짜를 포함하고, 최대 365일입니다.
              둘 다 생략하면 **최근 90일**(오늘 포함)입니다.
            - `delayed=true`는 도착 희망일이 오늘(한국 시간) 이전인데 아직 도착하지 않은(승인 대기·출고 대기·배송 중) 요청서만 조회합니다.
            - `keyword`는 요청 번호, 지점 코드, 품목의 SKU·부품명 일부로 검색합니다. 대소문자를 구분하지 않고 앞뒤 공백은 무시합니다.
            - 기본값은 한 페이지 20개, 요청일 최신순입니다. `page`는 **0부터** 시작하고, `size`는 10·20·50만 가능합니다.
            - 정렬(`sort`)은 `requestedAt`, `requestedDeliveryDate`, `totalQuantity`, `totalAmount`만 가능합니다. 예: `sort=totalAmount,desc`
            """)
    @ApiResponse(responseCode = "200", description = "조회 성공", useReturnTypeSchema = true,
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(value = LIST_RESPONSE)))
    @ApiResponse(responseCode = "400", description = """
            요청 값 오류
            - 없는 상태 값 (예: `status=DRAFT`)
            - 날짜 형식 오류 (`yyyy-MM-dd`가 아님)
            - `from`, `to` 중 하나만 보냄, `from`이 `to`보다 늦음, 기간이 365일을 넘음
            - `delayed`가 true/false가 아님
            - `size`가 10·20·50이 아님
            - 허용하지 않는 정렬 필드 (예: `sort=note,asc`)
            """,
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = INVALID_REQUEST)))
    @RequireRoles({Role.ADMIN, Role.HQ_MANAGER, Role.HQ_STAFF, Role.BRANCH_MANAGER, Role.BRANCH_STAFF})
    @GetMapping
    ApiResult<PageResponse<SalesOrderSummaryResponse>> getSalesOrders(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Parameter(description = "상태 (여러 개 가능, 생략: 거절을 뺀 전체)")
            @RequestParam(name = "status", required = false) List<SalesOrderStatus> status,
            @Parameter(description = "지점 코드 (본사만 사용, 정확히 일치)", example = "WH-BR-001")
            @RequestParam(name = "branchCode", required = false) String branchCode,
            @Parameter(description = "요청일 시작 (yyyy-MM-dd, to와 함께 사용)", example = "2026-11-01")
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "요청일 끝 (yyyy-MM-dd, 이 날짜 포함, from과 함께 사용)", example = "2026-12-09")
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Parameter(description = "true: 지연 요청서만, 생략·false: 거르지 않음")
            @RequestParam(name = "delayed", required = false) Boolean delayed,
            @Parameter(description = "검색어 (요청 번호·지점 코드·SKU·부품명의 일부)", example = "브레이크")
            @RequestParam(name = "keyword", required = false) String keyword,
            @ParameterObject @PageableDefault(size = 20, sort = "requestedAt", direction = Sort.Direction.DESC) Pageable pageable);

    @Operation(summary = "지점 발주 요청서 KPI 요약", description = """
            목록 화면 상단 카드의 건수를 조회합니다. (화면 SO-01 본사, SO-04 지점)

            **허용 역할**: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF

            **동작 규칙**
            - 본사·관리자는 전체 지점, 지점 사용자는 **자기 지점** 요청서만 셉니다.
            - 요청일 기간은 **목록과 같은 규칙**입니다. `from`, `to`를 둘 다 보내거나 둘 다 생략하고,
              생략하면 **최근 90일**(오늘 포함), 최대 365일입니다. 카드를 눌러 같은 기간의 목록을 열면 건수가 같습니다.
            - 기간 외의 목록 검색 조건(상태·지점·검색어)은 적용하지 않습니다.
            - `activeTotal`: 거절을 뺀 전체 (상태를 고르지 않은 목록의 건수와 같음)
            - `requested`: 승인 대기, `approved`: 출고 대기, `shipped`: 배송 중(지점 화면의 도착 대기)
            - `delayed`: 도착 희망일이 오늘(한국 시간) 이전인데 아직 도착하지 않은 요청서 (`delayed=true` 목록의 건수와 같음)
            """)
    @ApiResponse(responseCode = "200", description = "조회 성공", useReturnTypeSchema = true,
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(value = KPI_RESPONSE)))
    @ApiResponse(responseCode = "400", description = """
            요청 값 오류
            - 날짜 형식 오류 (`yyyy-MM-dd`가 아님)
            - `from`, `to` 중 하나만 보냄, `from`이 `to`보다 늦음, 기간이 365일을 넘음
            """,
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = INVALID_REQUEST)))
    @RequireRoles({Role.ADMIN, Role.HQ_MANAGER, Role.HQ_STAFF, Role.BRANCH_MANAGER, Role.BRANCH_STAFF})
    @GetMapping("/summary")
    ApiResult<SalesOrderKpiResponse> getKpi(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Parameter(description = "요청일 시작 (yyyy-MM-dd, to와 함께 사용)", example = "2026-11-01")
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "요청일 끝 (yyyy-MM-dd, 이 날짜 포함, from과 함께 사용)", example = "2026-12-09")
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to);

    @Operation(summary = "지점 발주 요청서 상세 조회", description = """
            요청 번호로 요청서 한 건의 헤더와 품목 목록을 조회합니다. (화면 SO-02)

            **허용 역할**: ADMIN, HQ_MANAGER, HQ_STAFF, BRANCH_MANAGER, BRANCH_STAFF

            **동작 규칙**
            - 본사·관리자는 모든 지점의 요청서를 볼 수 있습니다.
            - 지점 사용자는 **자기 지점** 요청서만 볼 수 있습니다. 다른 지점 요청서는 존재 여부를 알 수 없도록 `404`입니다.
            - 품목의 부품명·단위·단가는 **작성 시점** 값입니다. 이후 부품 정보가 바뀌어도 그대로입니다.
            """)
    @ApiResponse(responseCode = "200", description = "조회 성공", useReturnTypeSchema = true,
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(value = CREATE_RESPONSE)))
    @ApiResponse(responseCode = "404", description = "요청서가 없거나 다른 지점의 요청서",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = SALES_ORDER_NOT_FOUND)))
    @RequireRoles({Role.ADMIN, Role.HQ_MANAGER, Role.HQ_STAFF, Role.BRANCH_MANAGER, Role.BRANCH_STAFF})
    @GetMapping("/{soNumber}")
    ApiResult<SalesOrderDetailResponse> getSalesOrder(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Parameter(description = "요청 번호", example = "SO-2026-0001")
            @PathVariable("soNumber") String soNumber);

    @Operation(summary = "지점 발주 요청서 임시저장")
    @RequireRoles({Role.BRANCH_MANAGER, Role.BRANCH_STAFF})
    @PostMapping("/drafts")
    ResponseEntity<ApiResult<SalesOrderDetailResponse>> createDraft(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Valid @RequestBody SalesOrderCreateRequest request);

    @Operation(summary = "지점 발주 요청서 초안 수정")
    @RequireRoles({Role.BRANCH_MANAGER, Role.BRANCH_STAFF})
    @PatchMapping("/{soNumber}")
    ApiResult<SalesOrderDetailResponse> updateDraft(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Parameter(description = "요청 번호", example = "SO-2026-0001")
            @PathVariable("soNumber") String soNumber,
            @Valid @RequestBody SalesOrderUpdateRequest request);

    @Operation(summary = "지점 발주 요청서 제출")
    @RequireRoles({Role.BRANCH_MANAGER, Role.BRANCH_STAFF})
    @PostMapping("/{soNumber}/submit")
    ApiResult<SalesOrderDetailResponse> submitSalesOrder(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Parameter(description = "요청 번호", example = "SO-2026-0001")
            @PathVariable("soNumber") String soNumber);

    @Operation(summary = "지점 발주 요청서 취소")
    @RequireRoles({Role.BRANCH_MANAGER, Role.BRANCH_STAFF})
    @PostMapping("/{soNumber}/cancel")
    ApiResult<SalesOrderDetailResponse> cancelSalesOrder(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Parameter(description = "요청 번호", example = "SO-2026-0001")
            @PathVariable("soNumber") String soNumber,
            @Valid @RequestBody SalesOrderCancelRequest request);

    // 요청 예시
    String CREATE_REQUEST = """
            {
              "requestedDeliveryDate": "2026-12-16",
              "note": "정비 대기 차량 2대",
              "lines": [
                { "sku": "OIL-FLT-001", "quantity": 10, "priority": "URGENT" },
                { "sku": "BRK-PAD-FR-001", "quantity": 2 }
              ]
            }""";

    // 응답 예시
    String CREATE_RESPONSE = """
            {
              "success": true,
              "data": {
                "soNumber": "SO-2026-0001",
                "branchCode": "WH-BR-001",
                "status": "REQUESTED",
                "urgent": true,
                "note": "정비 대기 차량 2대",
                "requestedBy": "BR001",
                "requestedByName": "이상철",
                "requestedAt": "2026-12-09T10:30:00",
                "requestedDeliveryDate": "2026-12-16",
                "totalQuantity": null,
                "totalAmount": 109000,
                "lines": [
                  { "lineNo": 1, "sku": "OIL-FLT-001", "name": "오일필터", "unit": "EA", "unitPrice": 3200, "quantity": 10, "priority": "URGENT" },
                  { "lineNo": 2, "sku": "BRK-PAD-FR-001", "name": "브레이크 패드 (전륜)", "unit": "SET", "unitPrice": 38500, "quantity": 2, "priority": "NORMAL" }
                ]
              },
              "error": null
            }""";

    String LIST_RESPONSE = """
            {
              "success": true,
              "data": {
                "content": [
                  {
                    "soNumber": "SO-2026-0001",
                    "branchCode": "WH-BR-001",
                    "status": "REQUESTED",
                    "urgent": true,
                    "delayed": false,
                    "lineCount": 2,
                    "totalQuantity": null,
                    "totalAmount": 109000,
                    "requestedBy": "BR001",
                    "requestedByName": "이상철",
                    "requestedAt": "2026-12-09T10:30:00",
                    "requestedDeliveryDate": "2026-12-16"
                  }
                ],
                "page": 0,
                "size": 20,
                "totalElements": 1,
                "totalPages": 1
              },
              "error": null
            }""";

    String KPI_RESPONSE = """
            {
              "success": true,
              "data": {
                "activeTotal": 6,
                "requested": 2,
                "approved": 1,
                "shipped": 2,
                "delayed": 2
              },
              "error": null
            }""";

    // 오류 응답 예시
    String INVALID_REQUEST = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "INVALID_REQUEST",
                "message": "요청 값이 올바르지 않습니다."
              }
            }""";

    String ITEM_NOT_FOUND = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "ITEM_NOT_FOUND",
                "message": "부품을 찾을 수 없습니다."
              }
            }""";

    String ITEM_INACTIVE = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "ITEM_INACTIVE",
                "message": "거래가 중단된 부품입니다."
              }
            }""";

    String SALES_ORDER_NUMBER_CONFLICT = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "SALES_ORDER_NUMBER_CONFLICT",
                "message": "다른 요청서와 요청 번호가 겹쳤습니다. 다시 시도해 주세요."
              }
            }""";

    String SALES_ORDER_NOT_FOUND = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "SALES_ORDER_NOT_FOUND",
                "message": "발주 요청서를 찾을 수 없습니다."
              }
            }""";

    String ITEM_SERVICE_UNAVAILABLE = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "ITEM_SERVICE_UNAVAILABLE",
                "message": "부품 정보를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요."
              }
            }""";
}