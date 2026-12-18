package erp.sales.salesorder.docs;

import erp.sales.common.auth.AuthUser;
import erp.sales.common.auth.CurrentUser;
import erp.sales.common.auth.RequireRoles;
import erp.sales.common.auth.Role;
import erp.sales.common.response.ApiResult;
import erp.sales.salesorder.SalesOrderStatus;
import erp.sales.salesorder.dto.request.*;
import erp.sales.salesorder.dto.response.SalesOrderDetailResponse;
import erp.sales.salesorder.dto.response.SalesOrderKpiResponse;
import erp.sales.salesorder.dto.response.SalesOrderListResponse;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.util.List;

// 지점 발주 요청서 API의 Swagger 문서 + URL 매핑 (컨트롤러는 이 인터페이스를 구현해서 로직만 가짐)
@Tag(name = "지점 발주 요청", description = "지점 발주 요청서(SO) 작성·임시저장·조회·수정·제출·취소·승인·반려·출고·도착 확인 API")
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
            - `status`는 여러 개를 보낼 수 있습니다. 예: `status=REQUESTED&status=APPROVED&status=SHIPPED`(진행 중)
            - `status`를 생략하면 **승인 대기·승인 처리 중·출고 대기·배송 중·도착**만 조회합니다. 거절(`REJECTED`)·작성 중(`DRAFT`)·취소(`CANCELLED`)는 직접 골랐을 때만 조회합니다.
            - 작성 중(`DRAFT`) 요청서는 **지점 사용자에게만** 보입니다. 본사·관리자는 `status=DRAFT`로 골라도 나오지 않습니다.
            - `from`, `to`는 요청일 기준이며 **둘 다 보내거나 둘 다 생략**합니다. 두 날짜를 포함하고, 최대 365일입니다.
              둘 다 생략하면 **최근 90일**(오늘 포함)입니다.
            - `delayed=true`는 도착 희망일이 오늘(한국 시간) 이전인데 아직 도착하지 않은(승인 대기·승인 처리 중·출고 대기·배송 중) 요청서만 조회합니다.
            - `keyword`는 요청 번호, 지점 코드, 품목의 SKU·부품명 일부로 검색합니다. 대소문자를 구분하지 않고 앞뒤 공백은 무시합니다.
            - 기본값은 한 페이지 20개, 요청일 최신순입니다. `page`는 **0부터** 시작하고, `size`는 10·20·50만 가능합니다.
            - 정렬(`sort`)은 `requestedAt`, `requestedDeliveryDate`, `totalQuantity`, `totalAmount`만 가능합니다. 예: `sort=totalAmount,desc`
            - 응답의 `statusCounts`(상태 탭 건수)는 `status`를 **뺀** 나머지 조건을 적용한 건수입니다. 어느 탭을 보고 있어도 탭 숫자는 같고, `all`은 `status`를 생략한 목록의 건수와 같습니다.
            """)
    @ApiResponse(responseCode = "200", description = "조회 성공", useReturnTypeSchema = true,
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(value = LIST_RESPONSE)))
    @ApiResponse(responseCode = "400", description = """
            요청 값 오류
            - 없는 상태 값 (예: `status=CANCELED`)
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
    ApiResult<SalesOrderListResponse> getSalesOrders(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Parameter(description = "상태 (여러 개 가능, 생략: 거절·작성 중·취소를 뺀 전체)")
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
            - `activeTotal`: 작성 중·거절·취소를 뺀 전체 (상태를 고르지 않은 목록의 건수, 목록 `statusCounts.all`과 같음)
            - `requested`: 승인 대기, `approved`: 출고 대기, `shipped`: 배송 중(지점 화면의 도착 대기)
            - 승인 처리 중(`APPROVING`)은 따로 세지 않고 `activeTotal`과 `delayed`에만 포함합니다. 목록의 `statusCounts.approving`으로 확인합니다.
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
            - 작성 중(`DRAFT`) 요청서는 같은 지점 사용자만 볼 수 있습니다. 본사·관리자가 조회하면 `404`입니다.
            - 취소 정보(`cancelledBy`, `cancelledByName`, `cancelledAt`, `cancelReason`, `cancelledBySide`)는 취소 전에는 `null`입니다. 본사 취소가 재고 해제 결과를 기다리는 동안(`APPROVED`)에도 `null`입니다.
            - `cancelledBySide`는 취소한 쪽입니다. `BRANCH`(지점 취소), `HQ`(본사 취소)
            - `hqCancelStarted`는 본사 취소를 시작했는지입니다. `true`이고 `APPROVED`면 재고 해제 결과를 기다리는 중이라 출고할 수 없고, 다시 본사 취소하면 됩니다.
            - `version`은 초안 수정·제출·취소를 요청할 때 그대로 보냅니다. 그 사이 다른 직원이 먼저 바꿨으면 409입니다.
            """)
    @ApiResponse(responseCode = "200", description = "조회 성공", useReturnTypeSchema = true,
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(value = CREATE_RESPONSE)))
    @ApiResponse(responseCode = "404", description = "요청서가 없거나, 다른 지점의 요청서이거나, 본사가 작성 중 요청서를 조회함",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = SALES_ORDER_NOT_FOUND)))
    @RequireRoles({Role.ADMIN, Role.HQ_MANAGER, Role.HQ_STAFF, Role.BRANCH_MANAGER, Role.BRANCH_STAFF})
    @GetMapping("/{soNumber}")
    ApiResult<SalesOrderDetailResponse> getSalesOrder(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Parameter(description = "요청 번호", example = "SO-2026-0001")
            @PathVariable("soNumber") String soNumber);

    @Operation(summary = "지점 발주 요청서 임시저장", description = """
            작성 중인 요청서를 본사에 보내지 않고 저장합니다. (화면 SO-05 임시저장)

            **허용 역할**: BRANCH_MANAGER, BRANCH_STAFF

            **동작 규칙**
            - 요청 본문과 검사 규칙은 **작성 API와 같습니다.** 저장 상태만 `DRAFT`(작성 중)입니다.
            - 요청 번호는 저장할 때 바로 부여됩니다. 요청 시각(`requestedAt`)은 저장 시각이고, 제출하면 제출 시각으로 바뀝니다.
            - 작성 중 요청서는 **같은 지점 사용자에게만** 보입니다. 본사 목록·상세·KPI에는 나오지 않습니다.
            - 저장한 뒤 초안 수정(`PATCH /{soNumber}`)으로 고치고, 제출(`POST /{soNumber}/submit`)로 본사에 보냅니다.
            - 성공하면 `Location` 헤더에 새 요청서의 주소가 담깁니다.
            """)
    @ApiResponse(responseCode = "201", description = "임시저장 성공 (저장된 요청서 상세 반환)", useReturnTypeSchema = true,
            headers = @Header(name = "Location", description = "새 요청서 주소 (예: /api/v1/sales-orders/SO-2026-0001)",
                    schema = @Schema(type = "string")),
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(value = DRAFT_RESPONSE)))
    @ApiResponse(responseCode = "400", description = "요청 값 오류 (작성 API와 같음)",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = INVALID_REQUEST)))
    @ApiResponse(responseCode = "404", description = "부품이 없음",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = ITEM_NOT_FOUND)))
    @ApiResponse(responseCode = "409", description = "거래 중단된 부품, 또는 동시 저장으로 요청 번호가 겹침 (다시 요청)",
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
    @PostMapping("/drafts")
    ResponseEntity<ApiResult<SalesOrderDetailResponse>> createDraft(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SalesOrderCreateRequest.class),
                            examples = @ExampleObject(value = CREATE_REQUEST)))
            @Valid @RequestBody SalesOrderCreateRequest request);

    @Operation(summary = "지점 발주 요청서 초안 수정", description = """
            작성 중(`DRAFT`)인 요청서를 고칩니다. (화면 SO-05)

            **허용 역할**: BRANCH_MANAGER, BRANCH_STAFF (자기 지점 요청서만)

            **동작 규칙**
            - `DRAFT` 상태만 수정할 수 있습니다. 제출한 뒤에는 취소하고 다시 작성합니다.
            - **보낸 필드만 바뀝니다.** 보내지 않은 필드는 그대로입니다. 바꿀 값이 하나도 없으면 400입니다.
            - 저장된 도착 희망일이 이미 지났어도 날짜를 보내지 않으면 수정할 수 있습니다. 제출할 때는 희망일을 다시 검사합니다.
            - **`version`(필수)**: 상세 조회에서 받은 버전을 그대로 보냅니다. 화면을 연 뒤 다른 직원이 먼저 저장해 버전이 바뀌었으면 `409 CONCURRENT_MODIFICATION`입니다.
              이때 입력은 그대로 두고 상세를 다시 불러와 최신 내용과 새 `version`으로 다시 저장합니다. 성공하면 응답의 새 `version`으로 바꿔 둡니다.
            - `note`에 빈 문자열(`""`)을 보내면 비고를 지웁니다.
            - `lines`를 보내면 품목 전체를 교체하고, 라인 번호를 1부터 다시 매기고, 긴급 여부·총 수량·총 금액을 다시 계산합니다.
            - 이미 있던 SKU는 **처음 저장한 부품명·단위·단가**를 그대로 쓰고, 새로 넣은 SKU만 부품 정보에서 지금 값을 가져옵니다.
            - 다른 지점 요청서는 존재 여부를 알 수 없도록 `404`입니다.
            """)
    @ApiResponse(responseCode = "200", description = "수정 성공 (수정된 요청서 상세 반환)", useReturnTypeSchema = true,
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(value = DRAFT_RESPONSE)))
    @ApiResponse(responseCode = "400", description = """
            요청 값 오류
            - `version` 누락
            - 버전 말고 바꿀 값이 하나도 없음 (`{"version": 0}`)
            - 보낸 도착 희망일이 오늘 이전이거나 60일 초과 (날짜를 보내지 않으면 저장된 날짜는 검사하지 않음)
            - 품목 0개 또는 100개 초과, 수량 1 미만, 같은 SKU가 두 줄
            - 비고 500자 초과, JSON 형식 오류
            """,
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = INVALID_REQUEST)))
    @ApiResponse(responseCode = "404", description = "요청서가 없거나 다른 지점의 요청서, 또는 새로 넣은 부품이 없음",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = {
                            @ExampleObject(name = "요청서 없음", value = SALES_ORDER_NOT_FOUND),
                            @ExampleObject(name = "부품 없음", value = ITEM_NOT_FOUND)
                    }))
    @ApiResponse(responseCode = "409", description = "작성 중이 아닌 요청서, 거래 중단된 부품, 또는 화면을 연 뒤 다른 직원이 먼저 수정함 (`version` 불일치)",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = {
                            @ExampleObject(name = "작성 중이 아님", value = SALES_ORDER_INVALID_STATUS),
                            @ExampleObject(name = "거래 중단 부품", value = ITEM_INACTIVE),
                            @ExampleObject(name = "동시 수정", value = CONCURRENT_MODIFICATION)
                    }))
    @ApiResponse(responseCode = "503", description = "부품 서비스 장애·응답 지연 (새 SKU를 넣었을 때만)",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = ITEM_SERVICE_UNAVAILABLE)))
    @RequireRoles({Role.BRANCH_MANAGER, Role.BRANCH_STAFF})
    @PatchMapping("/{soNumber}")
    ApiResult<SalesOrderDetailResponse> updateDraft(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Parameter(description = "요청 번호", example = "SO-2026-0001")
            @PathVariable("soNumber") String soNumber,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SalesOrderUpdateRequest.class),
                            examples = @ExampleObject(value = UPDATE_REQUEST)))
            @Valid @RequestBody SalesOrderUpdateRequest request);

    @Operation(summary = "지점 발주 요청서 제출", description = """
            작성 중(`DRAFT`) 요청서를 본사에 제출합니다. 상태가 `REQUESTED`(승인 대기)가 됩니다.

            **허용 역할**: BRANCH_MANAGER, BRANCH_STAFF (자기 지점 요청서만)

            **동작 규칙**
            - `DRAFT` 상태만 제출할 수 있습니다.
            - 요청 시각(`requestedAt`)은 제출 시각(한국 시간)으로 바뀝니다. 요청자는 처음 저장한 사람 그대로입니다.
            - 임시저장해 둔 사이 도착 희망일이 오늘 이전이 되었으면 제출할 수 없습니다(400). 초안 수정으로 날짜를 바꾼 뒤 제출합니다.
            - **`version`(필수)**: 상세 조회에서 받은 버전을 보냅니다. 화면을 연 뒤 다른 직원이 내용을 바꿨으면 `409 CONCURRENT_MODIFICATION`이고, 보지 못한 내용이 제출되지 않습니다.
            """)
    @ApiResponse(responseCode = "200", description = "제출 성공 (제출된 요청서 상세 반환)", useReturnTypeSchema = true,
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(value = CREATE_RESPONSE)))
    @ApiResponse(responseCode = "400", description = "도착 희망일이 오늘 이전, `version` 누락",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = INVALID_REQUEST)))
    @ApiResponse(responseCode = "404", description = "요청서가 없거나 다른 지점의 요청서",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = SALES_ORDER_NOT_FOUND)))
    @ApiResponse(responseCode = "409", description = "작성 중이 아닌 요청서, 또는 화면을 연 뒤 다른 직원이 먼저 수정함 (`version` 불일치)",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = {
                            @ExampleObject(name = "작성 중이 아님", value = SALES_ORDER_INVALID_STATUS),
                            @ExampleObject(name = "동시 수정", value = CONCURRENT_MODIFICATION)
                    }))
    @RequireRoles({Role.BRANCH_MANAGER, Role.BRANCH_STAFF})
    @PostMapping("/{soNumber}/submit")
    ApiResult<SalesOrderDetailResponse> submitSalesOrder(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Parameter(description = "요청 번호", example = "SO-2026-0001")
            @PathVariable("soNumber") String soNumber,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SalesOrderSubmitRequest.class),
                            examples = @ExampleObject(value = SUBMIT_REQUEST)))
            @Valid @RequestBody SalesOrderSubmitRequest request);

    @Operation(summary = "지점 발주 요청서 취소", description = """
            승인 전 요청서를 지점이 취소합니다. 상태가 `CANCELLED`(취소)가 됩니다.

            **허용 역할**: BRANCH_MANAGER, BRANCH_STAFF (자기 지점 요청서만)

            **동작 규칙**
            - `DRAFT`(작성 중), `REQUESTED`(승인 대기)만 취소할 수 있습니다. 승인·반려된 뒤에는 취소할 수 없습니다.
            - 본사가 승인하는 중(`APPROVING`, 재고 예약 결과를 기다리는 중)이면 재고가 이미 잡혔을 수 있어 `409 SALES_ORDER_APPROVING`입니다.
            - 취소 사유는 필수입니다. (공백 불가, 200자 이하)
            - 취소자는 로그인 사용자, 취소 시각은 요청 시각(한국 시간)으로 기록되고 상세 응답에 담깁니다.
            - 승인 전이므로 재고에는 영향이 없습니다.
            - **`version`(필수)**: 상세 조회에서 받은 버전을 보냅니다. 화면을 연 뒤 다른 직원이 초안을 바꿨으면 `409 CONCURRENT_MODIFICATION`입니다.
            """)
    @ApiResponse(responseCode = "200", description = "취소 성공 (취소된 요청서 상세 반환)", useReturnTypeSchema = true,
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(value = CANCEL_RESPONSE)))
    @ApiResponse(responseCode = "400", description = "취소 사유가 없거나 비어 있음, 200자 초과, `version` 누락",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = INVALID_REQUEST)))
    @ApiResponse(responseCode = "404", description = "요청서가 없거나 다른 지점의 요청서",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = SALES_ORDER_NOT_FOUND)))
    @ApiResponse(responseCode = "409", description = "취소할 수 없는 상태 (이미 취소됨, 승인·반려 이후), 본사 승인 처리 중, 또는 화면을 연 뒤 다른 직원이 먼저 수정함 (`version` 불일치)",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = {
                            @ExampleObject(name = "취소할 수 없는 상태", value = SALES_ORDER_INVALID_STATUS),
                            @ExampleObject(name = "승인 처리 중", value = SALES_ORDER_APPROVING),
                            @ExampleObject(name = "동시 수정", value = CONCURRENT_MODIFICATION)
                    }))
    @RequireRoles({Role.BRANCH_MANAGER, Role.BRANCH_STAFF})
    @PostMapping("/{soNumber}/cancel")
    ApiResult<SalesOrderDetailResponse> cancelSalesOrder(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Parameter(description = "요청 번호", example = "SO-2026-0001")
            @PathVariable("soNumber") String soNumber,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SalesOrderCancelRequest.class),
                            examples = @ExampleObject(value = CANCEL_REQUEST)))
            @Valid @RequestBody SalesOrderCancelRequest request);

    @Operation(summary = "지점 발주 요청서 승인", description = """
            승인 대기 요청서를 본사가 승인하고, 본사 창고 재고를 예약합니다. 상태가 `APPROVED`(승인, 출고 대기)가 됩니다.

            **허용 역할**: ADMIN, HQ_MANAGER

            **동작 규칙**
            - `REQUESTED`(승인 대기)와 `APPROVING`(승인 처리 중)만 승인할 수 있습니다.
            - 요청 지점의 공급 본사 창고에서 품목별 수량만큼 재고를 **예약**합니다. 예약한 재고는 다른 요청서가 가져갈 수 없고, 출고할 때 실제로 빠집니다.
            - 가용 재고가 부족하면 `409 SALES_ORDER_INSUFFICIENT_STOCK`, 지점이나 공급 창고가 사용 중이 아니면 `409 INVALID_SUPPLY_WAREHOUSE`이고 요청서는 `REQUESTED`로 남습니다. 반려하거나 재고가 채워진 뒤 다시 승인합니다.
            - 단, 거절됐더라도 같은 요청서의 다른 승인 요청이 아직 처리 중이거나, 앞서 결과를 모르고(503) 끝난 승인 요청이 있었으면 `409 SALES_ORDER_STILL_APPROVING`이고 **`APPROVING`으로 남습니다.** 그 요청이 늦게 도착해 재고를 잡을 수 있어서 반려·지점 취소를 열지 않습니다.
              - 처리 중이던 요청까지 모두 거절로 끝나면 `REQUESTED`로 돌아가 반려·취소할 수 있습니다.
              - 결과를 모르고 끝난 요청이 있었으면 재고가 채워진 뒤 다시 승인해야 승인됩니다.
            - 이 요청서의 재고 예약이 이미 해제됐으면 `409 SALES_ORDER_RESERVATION_RELEASED`이고 요청서는 `REQUESTED`로 남습니다. 다시 승인해도 같은 결과이므로 반려합니다.
            - 재고 처리 결과를 받지 못하면 `503`이고 요청서는 `APPROVING`으로 남습니다. 이때는 지점 취소·본사 반려가 막히고(`409 SALES_ORDER_APPROVING`), **다시 승인**하면 처음 정한 창고로 같은 예약을 확인해 승인됩니다. 재고는 한 번만 잡힙니다.
            - 승인자는 로그인 사용자, 승인 시각은 요청 시각(한국 시간)으로 기록되고, 상세 응답에 재고를 잡은 창고(`fromWarehouseCode`)와 함께 담깁니다.
            - 요청 본문은 없습니다. 승인 대기 요청서는 내용이 바뀌지 않으므로 `version`을 보내지 않습니다.
            - 같은 요청서에 승인·반려·지점 취소가 동시에 들어오면 먼저 처리된 요청만 성공합니다. 뒤 요청이 승인·반려면 `409 SALES_ORDER_INVALID_STATUS`, 승인 전 화면에서 보낸 지점 취소면 `409 CONCURRENT_MODIFICATION`입니다.
            - 작성 중(`DRAFT`) 요청서는 본사에 보이지 않으므로 `404`입니다.
            """)
    @ApiResponse(responseCode = "200", description = "승인 성공 (승인된 요청서 상세 반환)", useReturnTypeSchema = true,
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(value = APPROVE_RESPONSE)))
    @ApiResponse(responseCode = "404", description = "요청서가 없거나 작성 중(`DRAFT`) 요청서",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = SALES_ORDER_NOT_FOUND)))
    @ApiResponse(responseCode = "409", description = "승인할 수 없는 상태 (이미 승인·반려·취소됨), 가용 재고 부족, 지점·공급 창고 사용 중지, 재고 예약이 이미 해제됨, 재승인이 거절돼 승인 처리 중으로 남음, 동시에 다른 승인이 상태를 되돌림",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = {
                            @ExampleObject(name = "승인할 수 없는 상태", value = SALES_ORDER_INVALID_STATUS),
                            @ExampleObject(name = "가용 재고 부족", value = SALES_ORDER_INSUFFICIENT_STOCK),
                            @ExampleObject(name = "창고 사용 중지", value = INVALID_SUPPLY_WAREHOUSE),
                            @ExampleObject(name = "재고 예약 해제됨", value = SALES_ORDER_RESERVATION_RELEASED),
                            @ExampleObject(name = "재승인 거절, 승인 처리 중 유지", value = SALES_ORDER_STILL_APPROVING),
                            @ExampleObject(name = "동시 수정", value = CONCURRENT_MODIFICATION)
                    }))
    @ApiResponse(responseCode = "503", description = "재고 처리 결과를 받지 못함 (요청서는 `APPROVING`으로 남음, 다시 승인)",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = INVENTORY_SERVICE_UNAVAILABLE)))
    @RequireRoles({Role.ADMIN, Role.HQ_MANAGER})
    @PostMapping("/{soNumber}/approve")
    ApiResult<SalesOrderDetailResponse> approveSalesOrder(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Parameter(description = "요청 번호", example = "SO-2026-0001")
            @PathVariable("soNumber") String soNumber);

    @Operation(summary = "지점 발주 요청서 반려", description = """
            승인 대기 요청서를 본사가 반려합니다. 상태가 `REJECTED`(반려)가 됩니다.

            **허용 역할**: ADMIN, HQ_MANAGER

            **동작 규칙**
            - `REQUESTED`(승인 대기)만 반려할 수 있습니다.
            - 반려 사유는 필수입니다. (공백 불가, 200자 이하) 지점이 상세에서 사유를 확인합니다.
            - 반려자는 로그인 사용자, 반려 시각은 요청 시각(한국 시간)으로 기록되고 상세 응답에 담깁니다.
            - 승인 전이므로 재고에는 영향이 없습니다.
            - 승인 처리 중(`APPROVING`)이면 재고가 이미 잡혔을 수 있어 `409 SALES_ORDER_APPROVING`입니다. 다시 승인해 결과를 정한 뒤 처리합니다.
            - 승인 대기 요청서는 내용이 바뀌지 않으므로 `version`을 보내지 않습니다.
            - 같은 요청서에 승인·반려·지점 취소가 동시에 들어오면 먼저 처리된 요청만 성공합니다. 뒤 요청이 승인·반려면 `409 SALES_ORDER_INVALID_STATUS`, 승인 전 화면에서 보낸 지점 취소면 `409 CONCURRENT_MODIFICATION`입니다.
            - 작성 중(`DRAFT`) 요청서는 본사에 보이지 않으므로 `404`입니다.
            """)
    @ApiResponse(responseCode = "200", description = "반려 성공 (반려된 요청서 상세 반환)", useReturnTypeSchema = true,
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(value = REJECT_RESPONSE)))
    @ApiResponse(responseCode = "400", description = "반려 사유가 없거나 비어 있음, 200자 초과",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = INVALID_REQUEST)))
    @ApiResponse(responseCode = "404", description = "요청서가 없거나 작성 중(`DRAFT`) 요청서",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = SALES_ORDER_NOT_FOUND)))
    @ApiResponse(responseCode = "409", description = "반려할 수 없는 상태 (이미 승인·반려·취소됨), 승인 처리 중",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = {
                            @ExampleObject(name = "반려할 수 없는 상태", value = SALES_ORDER_INVALID_STATUS),
                            @ExampleObject(name = "승인 처리 중", value = SALES_ORDER_APPROVING)
                    }))
    @RequireRoles({Role.ADMIN, Role.HQ_MANAGER})
    @PostMapping("/{soNumber}/reject")
    ApiResult<SalesOrderDetailResponse> rejectSalesOrder(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Parameter(description = "요청 번호", example = "SO-2026-0001")
            @PathVariable("soNumber") String soNumber,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SalesOrderRejectRequest.class),
                            examples = @ExampleObject(value = REJECT_REQUEST)))
            @Valid @RequestBody SalesOrderRejectRequest request);

    @Operation(summary = "지점 발주 요청서 본사 취소", description = """
            승인된 요청서를 출고 전에 본사가 취소하고, 승인할 때 잡아 둔 본사 창고 재고 예약을 해제합니다. 상태가 `CANCELLED`(취소)가 됩니다.

            **허용 역할**: ADMIN, HQ_MANAGER

            **동작 규칙**
            - `APPROVED`(승인, 출고 대기)만 취소할 수 있습니다. 승인 대기(`REQUESTED`)는 반려를 사용합니다.
            - 출고를 시작한(재고 확정 결과를 기다리는) 요청서는 재고가 이미 빠졌을 수 있어 `409 SALES_ORDER_INVALID_STATUS`입니다.
            - 취소 사유는 필수입니다. (공백 불가, 200자 이하)
            - 취소자는 **처음 취소를 누른** 로그인 사용자, 취소 시각은 그 요청 시각(한국 시간)으로 기록되고, 상세 응답에 `cancelledBySide: "HQ"`와 함께 담깁니다.
            - **`version`(필수)**: 상세 조회에서 받은 버전을 보냅니다. 화면을 연 뒤 다른 직원이 요청서를 바꿨으면 `409 CONCURRENT_MODIFICATION`입니다.
            - 재고 처리 결과를 받지 못하면 `503`이고 요청서는 `APPROVED`로 남습니다. 상세의 `hqCancelStarted`가 `true`가 되고 출고가 막히며(`409 SALES_ORDER_INVALID_STATUS`), 다시 취소하면(다른 직원이어도) 처음 취소자·사유로 끝납니다. 재고 예약은 한 번만 풀립니다.
            - 다시 취소할 때 `version`은 처음 누른 화면의 값이나 새로고침한 상세의 값만 받습니다. 그 밖의 값은 `409 CONCURRENT_MODIFICATION`입니다.
            - 재고 처리 결과를 받지 못했더라도 그사이 다른 직원의 취소가 끝났으면 `503` 대신 취소된 요청서 상세(`200`)를 돌려줍니다.
            - 재고 예약이 이미 출고에 쓰였으면 `409 SALES_ORDER_INVALID_STATUS`입니다. 이때는 취소 시작 기록을 지워 요청서를 취소 전 상태로 되돌립니다. (다시 출고하면 출고가 끝납니다)
            - 재고 예약 도입 전에 승인돼 예약이 없는 요청서나, Inventory에서 예약을 찾을 수 없는 요청서는 풀어야 할 재고가 없으므로 해제 없이 바로 취소합니다.
            - 작성 중(`DRAFT`) 요청서는 본사에 보이지 않으므로 `404`입니다.
            """)
    @ApiResponse(responseCode = "200", description = "취소 성공 (취소된 요청서 상세 반환)", useReturnTypeSchema = true,
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(value = HQ_CANCEL_RESPONSE)))
    @ApiResponse(responseCode = "400", description = "취소 사유가 없거나 비어 있음, 200자 초과, `version` 누락",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = INVALID_REQUEST)))
    @ApiResponse(responseCode = "404", description = "요청서가 없거나 작성 중(`DRAFT`) 요청서",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = SALES_ORDER_NOT_FOUND)))
    @ApiResponse(responseCode = "409", description = "취소할 수 없는 상태 (출고 대기가 아님, 출고를 시작함, 예약이 이미 출고에 쓰임), 화면을 연 뒤 다른 직원이 먼저 처리함 (`version` 불일치)",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = {
                            @ExampleObject(name = "취소할 수 없는 상태", value = SALES_ORDER_INVALID_STATUS),
                            @ExampleObject(name = "동시 수정", value = CONCURRENT_MODIFICATION)
                    }))
    @ApiResponse(responseCode = "503", description = "재고 처리 결과를 받지 못함 (요청서는 `APPROVED`로 남음, 다시 취소)",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = INVENTORY_SERVICE_UNAVAILABLE)))
    @RequireRoles({Role.ADMIN, Role.HQ_MANAGER})
    @PostMapping("/{soNumber}/hq-cancel")
    ApiResult<SalesOrderDetailResponse> hqCancelSalesOrder(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Parameter(description = "요청 번호", example = "SO-2026-0001")
            @PathVariable("soNumber") String soNumber,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SalesOrderCancelRequest.class),
                            examples = @ExampleObject(value = HQ_CANCEL_REQUEST)))
            @Valid @RequestBody SalesOrderCancelRequest request);

    @Operation(summary = "지점 발주 요청서 출고", description = """
            승인된 요청서를 본사 창고에서 출고합니다. 상태가 `SHIPPED`(배송 중)가 됩니다.

            **허용 역할**: ADMIN, HQ_MANAGER, HQ_STAFF

            **동작 규칙**
            - `APPROVED`(승인, 출고 대기)만 출고할 수 있습니다.
            - 승인할 때 잡아 둔 재고 예약을 확정해 본사 창고 재고를 실제로 뺍니다. 지점 창고 재고는 도착 확인 때 늘어납니다.
            - 출고자는 **처음 출고를 누른** 로그인 사용자, 출고 시각은 그 요청 시각(한국 시간)으로 기록되고 상세 응답에 담깁니다.
            - **`shippedDate`(필수)**: 실제 출고한 날(`yyyy-MM-dd`). 승인일부터 오늘(한국 시간)까지만 받고, 미래이거나 승인일 전이면 `400`입니다. 출고 시각(`shippedAt`)과 따로 저장합니다.
            - `trackingNumber`(선택, 50자 이하): 송장번호. `shipMemo`(선택, 500자 이하): 출고 메모. 앞뒤 공백을 지운 뒤 길이를 검사하고, 비우면 `null`로 저장합니다.
            - 세 값은 **처음 출고를 누른 요청**의 값으로 남습니다. 재고 처리 결과를 받지 못해 다시 출고할 때 다른 값을 보내도 처음 값을 유지합니다.
            - **`version`(필수)**: 상세 조회에서 받은 버전을 보냅니다. 화면을 연 뒤 다른 직원이 요청서를 바꿨으면 `409 CONCURRENT_MODIFICATION`, 다른 직원이 먼저 출고를 끝냈으면 `409`(`SALES_ORDER_INVALID_STATUS` 또는 `CONCURRENT_MODIFICATION`)입니다.
            - 재고 처리 결과를 받지 못하면 `503`이고 요청서는 `APPROVED`로 남습니다. 다시 출고하면(다른 직원이어도) 처음 출고한 사람으로 재고 확정을 요청하므로, 재고는 한 번만 빠지고 출고자도 Inventory 출고 이력과 같습니다.
            - 다시 출고할 때 `version`은 처음 누른 화면의 값이나 새로고침한 상세의 값만 받습니다. 그 밖의 값은 `409 CONCURRENT_MODIFICATION`입니다.
            - 재고 처리 결과를 받지 못했더라도 그사이 다른 직원의 출고가 끝났으면 `503` 대신 출고된 요청서 상세(`200`)를 돌려줍니다.
            - 재고 예약이 없거나 해제된 요청서는 `409 SALES_ORDER_RESERVATION_INVALID`입니다. (재고 예약 도입 전에 승인된 요청서 포함)
            - 본사 취소를 시작한(재고 해제 결과를 기다리는, 상세의 `hqCancelStarted`가 `true`인) 요청서는 `409 SALES_ORDER_INVALID_STATUS`입니다.
            - 작성 중(`DRAFT`) 요청서는 본사에 보이지 않으므로 `404`입니다.
            """)
    @ApiResponse(responseCode = "200", description = "출고 성공 (출고된 요청서 상세 반환)", useReturnTypeSchema = true,
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(value = SHIP_RESPONSE)))
    @ApiResponse(responseCode = "400", description = "`version`·`shippedDate` 누락, 출고 일자가 미래이거나 승인일 전, 송장번호·메모 길이 초과",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = INVALID_REQUEST)))
    @ApiResponse(responseCode = "404", description = "요청서가 없거나 작성 중(`DRAFT`) 요청서",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = SALES_ORDER_NOT_FOUND)))
    @ApiResponse(responseCode = "409", description = "출고할 수 없는 상태, 화면을 연 뒤 다른 직원이 먼저 처리함 (`version` 불일치), 재고 예약이 없거나 해제됨",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = {
                            @ExampleObject(name = "출고 대기가 아님", value = SALES_ORDER_INVALID_STATUS),
                            @ExampleObject(name = "동시 수정", value = CONCURRENT_MODIFICATION),
                            @ExampleObject(name = "재고 예약 없음", value = SALES_ORDER_RESERVATION_INVALID)
                    }))
    @ApiResponse(responseCode = "503", description = "재고 처리 결과를 받지 못함 (요청서는 `APPROVED`로 남음, 다시 출고)",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = INVENTORY_SERVICE_UNAVAILABLE)))
    @RequireRoles({Role.ADMIN, Role.HQ_MANAGER, Role.HQ_STAFF})
    @PostMapping("/{soNumber}/ship")
    ApiResult<SalesOrderDetailResponse> shipSalesOrder(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Parameter(description = "요청 번호", example = "SO-2026-0001")
            @PathVariable("soNumber") String soNumber,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SalesOrderShipRequest.class),
                            examples = @ExampleObject(value = SHIP_REQUEST)))
            @Valid @RequestBody SalesOrderShipRequest request);

    @Operation(summary = "지점 발주 요청서 도착 확인", description = """
            본사에서 출고한 요청서의 물품이 지점에 도착했음을 확인합니다. 상태가 `RECEIVED`(도착)가 됩니다.

            **허용 역할**: BRANCH_MANAGER, BRANCH_STAFF (자기 지점 요청서만)

            **동작 규칙**
            - `SHIPPED`(배송 중)만 도착 확인할 수 있습니다.
            - **`items`(필수)**: 요청서의 모든 품목을 한 줄씩 보내고, 품목마다 실제로 도착한 수량(`receivedQuantity`, 0 이상 출고 수량 이하)을 적습니다. 도착 수량만큼만 지점 창고 재고를 늘립니다.
            - **`discrepancyReason`**: 출고 수량과 다르게 도착한 품목이 하나라도 있으면 필수입니다(`MISSING` 배송 누락, `DAMAGED` 파손, `OTHER` 기타). 모두 출고 수량대로 도착했으면 보내지 않습니다.
            - **`memo`**: 500자 이하, 차이 사유가 `OTHER`면 필수입니다.
            - 품목이 빠지거나 남거나 같은 SKU가 두 줄이거나, 도착 수량이 범위를 벗어나거나, 차이 사유·메모 규칙을 어기면 `400`이고 재고를 건드리지 않습니다.
            - 도착 확인은 한 번만 합니다. 모자란 수량이 나중에 도착해도 이 요청서로 추가 입고하지 않습니다.
            - 수령자는 **처음 도착 확인을 누른** 로그인 사용자, 수령 시각은 그 요청 시각(한국 시간)으로 기록되고 상세 응답에 담깁니다.
            - **`version`(필수)**: 상세 조회에서 받은 버전을 보냅니다. 화면을 연 뒤 요청서가 바뀌었으면 `409 CONCURRENT_MODIFICATION`, 다른 직원이 먼저 도착 확인을 끝냈으면 `409`(`SALES_ORDER_INVALID_STATUS` 또는 `CONCURRENT_MODIFICATION`)입니다.
            - 재고 처리 결과를 받지 못하면 `503`이고 요청서는 `SHIPPED`로 남습니다. 다시 도착 확인하면(다른 직원이어도) 처음 확인한 사람으로 지점 입고를 요청하므로, 재고는 한 번만 늘고 수령자도 Inventory 입고 이력과 같습니다.
            - 재고 처리 결과를 받지 못했더라도 그사이 다른 직원의 도착 확인이 끝났으면 `503` 대신 도착한 요청서 상세(`200`)를 돌려줍니다.
            - 재고 처리 결과를 받지 못해 `SHIPPED`로 남은 요청서는 상세의 `receivingStarted`가 `true`이고, 처음 입력한 품목별 `receivedQuantity`·`receiveDiscrepancyReason`·`receiveMemo`가 담깁니다. 다른 직원도 이 값을 그대로 보내 다시 도착 확인하면 됩니다. (수령자는 `RECEIVED`가 된 뒤에 보입니다)
            - 재고 처리 결과를 받지 못해 다시 도착 확인할 때 `version`은 처음 누른 화면의 값이나 새로고침한 상세의 값만 받습니다. 그 밖의 값은 `409 CONCURRENT_MODIFICATION`입니다.
            - 다시 도착 확인할 때는 처음과 같은 `items`·`discrepancyReason`·`memo`를 보내야 합니다. 다르면 `409 SALES_ORDER_ARRIVAL_MISMATCH`입니다.
            - 출고 기록과 맞지 않아 지점 재고에 반영할 수 없으면 `409 SALES_ORDER_ARRIVAL_REJECTED`이고 요청서는 `SHIPPED`로 남습니다.
              - 지점 재고에 반영되지 않았으므로 도착 확인 시작 기록(수령자·도착 수량·차이 사유·메모)을 지웁니다. 상세의 `receivingStarted`가 `false`로 돌아갑니다.
              - 상세를 새로고침해 받은 `version`으로 도착 수량을 확인해 다시 도착 확인하면 됩니다. 처음 누른 화면의 `version`은 `409 CONCURRENT_MODIFICATION`입니다.
            - 다른 지점의 요청서는 `404`입니다.
            """)
    @ApiResponse(responseCode = "200", description = "도착 확인 성공 (도착한 요청서 상세 반환)", useReturnTypeSchema = true,
            content = @Content(mediaType = "application/json",
                    examples = @ExampleObject(value = RECEIVE_RESPONSE)))
    @ApiResponse(responseCode = "400", description = "`version`·`items` 누락, 도착 수량·차이 사유·메모 규칙 위반",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = INVALID_REQUEST)))
    @ApiResponse(responseCode = "404", description = "요청서가 없거나 다른 지점의 요청서",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = SALES_ORDER_NOT_FOUND)))
    @ApiResponse(responseCode = "409", description = "도착 확인할 수 없는 상태, 화면을 연 뒤 요청서가 바뀜 (`version` 불일치), 처음 도착 확인한 내용과 다름, 출고 기록과 맞지 않음",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = {
                            @ExampleObject(name = "배송 중이 아님", value = SALES_ORDER_INVALID_STATUS),
                            @ExampleObject(name = "동시 수정", value = CONCURRENT_MODIFICATION),
                            @ExampleObject(name = "처음 도착 확인한 내용과 다름", value = SALES_ORDER_ARRIVAL_MISMATCH),
                            @ExampleObject(name = "출고 기록과 맞지 않음", value = SALES_ORDER_ARRIVAL_REJECTED)
                    }))
    @ApiResponse(responseCode = "503", description = "재고 처리 결과를 받지 못함 (요청서는 `SHIPPED`로 남음, 다시 도착 확인)",
            content = @Content(mediaType = "application/json",
                    schema = @Schema(implementation = ApiResult.class),
                    examples = @ExampleObject(value = INVENTORY_SERVICE_UNAVAILABLE)))
    @RequireRoles({Role.BRANCH_MANAGER, Role.BRANCH_STAFF})
    @PostMapping("/{soNumber}/receive")
    ApiResult<SalesOrderDetailResponse> receiveSalesOrder(
            @Parameter(hidden = true) @CurrentUser AuthUser user,
            @Parameter(description = "요청 번호", example = "SO-2026-0001")
            @PathVariable("soNumber") String soNumber,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = SalesOrderReceiveRequest.class),
                            examples = @ExampleObject(value = RECEIVE_REQUEST)))
            @Valid @RequestBody SalesOrderReceiveRequest request);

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

    String UPDATE_REQUEST = """
            {
              "version": 0,
              "requestedDeliveryDate": "2026-12-18",
              "note": "수량 조정",
              "lines": [
                { "sku": "BRK-PAD-FR-001", "quantity": 3 },
                { "sku": "BAT-12V-60", "quantity": 1, "priority": "URGENT" }
              ]
            }""";

    String SUBMIT_REQUEST = """
            {
              "version": 2
            }""";

    String CANCEL_REQUEST = """
            {
              "version": 0,
              "reason": "중복 요청으로 취소"
            }""";

    String HQ_CANCEL_REQUEST = """
            {
              "version": 3,
              "reason": "지점 요청으로 출고 전 취소"
            }""";

    String REJECT_REQUEST = """
            {
              "reason": "본사 재고 부족으로 다음 주에 다시 요청해 주세요"
            }""";

    String SHIP_REQUEST = """
            {
              "version": 3,
              "shippedDate": "2026-12-10",
              "trackingNumber": "6123-4567-8901",
              "shipMemo": "오후 자체 트럭 배송"
            }""";

    String RECEIVE_REQUEST = """
            {
              "version": 5,
              "items": [
                { "sku": "OIL-FLT-001", "receivedQuantity": 10 },
                { "sku": "BRK-PAD-FR-001", "receivedQuantity": 1 }
              ],
              "discrepancyReason": "DAMAGED",
              "memo": "박스 모서리 파손"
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
                "cancelledBy": null,
                "cancelledByName": null,
                "cancelledAt": null,
                "cancelReason": null,
                "cancelledBySide": null,
                "hqCancelStarted": false,
                "approvedBy": null,
                "approvedByName": null,
                "approvedAt": null,
                "rejectedBy": null,
                "rejectedByName": null,
                "rejectedAt": null,
                "rejectReason": null,
                "fromWarehouseCode": null,
                "shippedBy": null,
                "shippedByName": null,
                "shippedAt": null,
                "shippedDate": null,
                "trackingNumber": null,
                "shipMemo": null,
                "receivedBy": null,
                "receivedByName": null,
                "receivedAt": null,
                "receivingStarted": false,
                "receiveDiscrepancyReason": null,
                "receiveMemo": null,
                "version": 0,
                "lines": [
                  { "lineNo": 1, "sku": "OIL-FLT-001", "name": "오일필터", "unit": "EA", "unitPrice": 3200, "quantity": 10, "priority": "URGENT", "receivedQuantity": null },
                  { "lineNo": 2, "sku": "BRK-PAD-FR-001", "name": "브레이크 패드 (전륜)", "unit": "SET", "unitPrice": 38500, "quantity": 2, "priority": "NORMAL", "receivedQuantity": null }
                ]
              },
              "error": null
            }""";

    String DRAFT_RESPONSE = """
            {
              "success": true,
              "data": {
                "soNumber": "SO-2026-0001",
                "branchCode": "WH-BR-001",
                "status": "DRAFT",
                "urgent": true,
                "note": "정비 대기 차량 2대",
                "requestedBy": "BR001",
                "requestedByName": "이상철",
                "requestedAt": "2026-12-09T10:30:00",
                "requestedDeliveryDate": "2026-12-16",
                "totalQuantity": null,
                "totalAmount": 109000,
                "cancelledBy": null,
                "cancelledByName": null,
                "cancelledAt": null,
                "cancelReason": null,
                "cancelledBySide": null,
                "hqCancelStarted": false,
                "approvedBy": null,
                "approvedByName": null,
                "approvedAt": null,
                "rejectedBy": null,
                "rejectedByName": null,
                "rejectedAt": null,
                "rejectReason": null,
                "fromWarehouseCode": null,
                "shippedBy": null,
                "shippedByName": null,
                "shippedAt": null,
                "shippedDate": null,
                "trackingNumber": null,
                "shipMemo": null,
                "receivedBy": null,
                "receivedByName": null,
                "receivedAt": null,
                "receivingStarted": false,
                "receiveDiscrepancyReason": null,
                "receiveMemo": null,
                "version": 0,
                "lines": [
                  { "lineNo": 1, "sku": "OIL-FLT-001", "name": "오일필터", "unit": "EA", "unitPrice": 3200, "quantity": 10, "priority": "URGENT", "receivedQuantity": null },
                  { "lineNo": 2, "sku": "BRK-PAD-FR-001", "name": "브레이크 패드 (전륜)", "unit": "SET", "unitPrice": 38500, "quantity": 2, "priority": "NORMAL", "receivedQuantity": null }
                ]
              },
              "error": null
            }""";

    String CANCEL_RESPONSE = """
            {
              "success": true,
              "data": {
                "soNumber": "SO-2026-0001",
                "branchCode": "WH-BR-001",
                "status": "CANCELLED",
                "urgent": true,
                "note": "정비 대기 차량 2대",
                "requestedBy": "BR001",
                "requestedByName": "이상철",
                "requestedAt": "2026-12-09T10:30:00",
                "requestedDeliveryDate": "2026-12-16",
                "totalQuantity": null,
                "totalAmount": 109000,
                "cancelledBy": "BR001",
                "cancelledByName": "이상철",
                "cancelledAt": "2026-12-09T14:00:00",
                "cancelReason": "중복 요청으로 취소",
                "cancelledBySide": "BRANCH",
                "hqCancelStarted": false,
                "approvedBy": null,
                "approvedByName": null,
                "approvedAt": null,
                "rejectedBy": null,
                "rejectedByName": null,
                "rejectedAt": null,
                "rejectReason": null,
                "fromWarehouseCode": null,
                "shippedBy": null,
                "shippedByName": null,
                "shippedAt": null,
                "shippedDate": null,
                "trackingNumber": null,
                "shipMemo": null,
                "receivedBy": null,
                "receivedByName": null,
                "receivedAt": null,
                "receivingStarted": false,
                "receiveDiscrepancyReason": null,
                "receiveMemo": null,
                "version": 2,
                "lines": [
                  { "lineNo": 1, "sku": "OIL-FLT-001", "name": "오일필터", "unit": "EA", "unitPrice": 3200, "quantity": 10, "priority": "URGENT", "receivedQuantity": null },
                  { "lineNo": 2, "sku": "BRK-PAD-FR-001", "name": "브레이크 패드 (전륜)", "unit": "SET", "unitPrice": 38500, "quantity": 2, "priority": "NORMAL", "receivedQuantity": null }
                ]
              },
              "error": null
            }""";

    String APPROVE_RESPONSE = """
            {
              "success": true,
              "data": {
                "soNumber": "SO-2026-0001",
                "branchCode": "WH-BR-001",
                "status": "APPROVED",
                "urgent": true,
                "note": "정비 대기 차량 2대",
                "requestedBy": "BR001",
                "requestedByName": "이상철",
                "requestedAt": "2026-12-09T10:30:00",
                "requestedDeliveryDate": "2026-12-16",
                "totalQuantity": null,
                "totalAmount": 109000,
                "cancelledBy": null,
                "cancelledByName": null,
                "cancelledAt": null,
                "cancelReason": null,
                "cancelledBySide": null,
                "hqCancelStarted": false,
                "approvedBy": "HQ002",
                "approvedByName": "박철수",
                "approvedAt": "2026-12-09T15:00:00",
                "rejectedBy": null,
                "rejectedByName": null,
                "rejectedAt": null,
                "rejectReason": null,
                "fromWarehouseCode": "WH-HQ-001",
                "shippedBy": null,
                "shippedByName": null,
                "shippedAt": null,
                "shippedDate": null,
                "trackingNumber": null,
                "shipMemo": null,
                "receivedBy": null,
                "receivedByName": null,
                "receivedAt": null,
                "receivingStarted": false,
                "receiveDiscrepancyReason": null,
                "receiveMemo": null,
                "version": 3,
                "lines": [
                  { "lineNo": 1, "sku": "OIL-FLT-001", "name": "오일필터", "unit": "EA", "unitPrice": 3200, "quantity": 10, "priority": "URGENT", "receivedQuantity": null },
                  { "lineNo": 2, "sku": "BRK-PAD-FR-001", "name": "브레이크 패드 (전륜)", "unit": "SET", "unitPrice": 38500, "quantity": 2, "priority": "NORMAL", "receivedQuantity": null }
                ]
              },
              "error": null
            }""";

    String HQ_CANCEL_RESPONSE = """
            {
              "success": true,
              "data": {
                "soNumber": "SO-2026-0001",
                "branchCode": "WH-BR-001",
                "status": "CANCELLED",
                "urgent": true,
                "note": "정비 대기 차량 2대",
                "requestedBy": "BR001",
                "requestedByName": "이상철",
                "requestedAt": "2026-12-09T10:30:00",
                "requestedDeliveryDate": "2026-12-16",
                "totalQuantity": null,
                "totalAmount": 109000,
                "cancelledBy": "HQ001",
                "cancelledByName": "김영희",
                "cancelledAt": "2026-12-10T09:30:00",
                "cancelReason": "지점 요청으로 출고 전 취소",
                "cancelledBySide": "HQ",
                "hqCancelStarted": true,
                "approvedBy": "HQ002",
                "approvedByName": "박철수",
                "approvedAt": "2026-12-09T15:00:00",
                "rejectedBy": null,
                "rejectedByName": null,
                "rejectedAt": null,
                "rejectReason": null,
                "fromWarehouseCode": "WH-HQ-001",
                "shippedBy": null,
                "shippedByName": null,
                "shippedAt": null,
                "shippedDate": null,
                "trackingNumber": null,
                "shipMemo": null,
                "receivedBy": null,
                "receivedByName": null,
                "receivedAt": null,
                "receivingStarted": false,
                "receiveDiscrepancyReason": null,
                "receiveMemo": null,
                "version": 5,
                "lines": [
                  { "lineNo": 1, "sku": "OIL-FLT-001", "name": "오일필터", "unit": "EA", "unitPrice": 3200, "quantity": 10, "priority": "URGENT", "receivedQuantity": null },
                  { "lineNo": 2, "sku": "BRK-PAD-FR-001", "name": "브레이크 패드 (전륜)", "unit": "SET", "unitPrice": 38500, "quantity": 2, "priority": "NORMAL", "receivedQuantity": null }
                ]
              },
              "error": null
            }""";

    String REJECT_RESPONSE = """
            {
              "success": true,
              "data": {
                "soNumber": "SO-2026-0001",
                "branchCode": "WH-BR-001",
                "status": "REJECTED",
                "urgent": true,
                "note": "정비 대기 차량 2대",
                "requestedBy": "BR001",
                "requestedByName": "이상철",
                "requestedAt": "2026-12-09T10:30:00",
                "requestedDeliveryDate": "2026-12-16",
                "totalQuantity": null,
                "totalAmount": 109000,
                "cancelledBy": null,
                "cancelledByName": null,
                "cancelledAt": null,
                "cancelReason": null,
                "cancelledBySide": null,
                "hqCancelStarted": false,
                "approvedBy": null,
                "approvedByName": null,
                "approvedAt": null,
                "rejectedBy": "HQ002",
                "rejectedByName": "박철수",
                "rejectedAt": "2026-12-09T15:00:00",
                "rejectReason": "본사 재고 부족으로 다음 주에 다시 요청해 주세요",
                "fromWarehouseCode": null,
                "shippedBy": null,
                "shippedByName": null,
                "shippedAt": null,
                "shippedDate": null,
                "trackingNumber": null,
                "shipMemo": null,
                "receivedBy": null,
                "receivedByName": null,
                "receivedAt": null,
                "receivingStarted": false,
                "receiveDiscrepancyReason": null,
                "receiveMemo": null,
                "version": 1,
                "lines": [
                  { "lineNo": 1, "sku": "OIL-FLT-001", "name": "오일필터", "unit": "EA", "unitPrice": 3200, "quantity": 10, "priority": "URGENT", "receivedQuantity": null },
                  { "lineNo": 2, "sku": "BRK-PAD-FR-001", "name": "브레이크 패드 (전륜)", "unit": "SET", "unitPrice": 38500, "quantity": 2, "priority": "NORMAL", "receivedQuantity": null }
                ]
              },
              "error": null
            }""";

    String SHIP_RESPONSE = """
            {
              "success": true,
              "data": {
                "soNumber": "SO-2026-0001",
                "branchCode": "WH-BR-001",
                "status": "SHIPPED",
                "urgent": true,
                "note": "정비 대기 차량 2대",
                "requestedBy": "BR001",
                "requestedByName": "이상철",
                "requestedAt": "2026-12-09T10:30:00",
                "requestedDeliveryDate": "2026-12-16",
                "totalQuantity": null,
                "totalAmount": 109000,
                "cancelledBy": null,
                "cancelledByName": null,
                "cancelledAt": null,
                "cancelReason": null,
                "cancelledBySide": null,
                "hqCancelStarted": false,
                "approvedBy": "HQ002",
                "approvedByName": "박철수",
                "approvedAt": "2026-12-09T15:00:00",
                "rejectedBy": null,
                "rejectedByName": null,
                "rejectedAt": null,
                "rejectReason": null,
                "fromWarehouseCode": "WH-HQ-001",
                "shippedBy": "HQ003",
                "shippedByName": "최민수",
                "shippedAt": "2026-12-10T09:00:00",
                "shippedDate": "2026-12-10",
                "trackingNumber": "6123-4567-8901",
                "shipMemo": "오후 자체 트럭 배송",
                "receivedBy": null,
                "receivedByName": null,
                "receivedAt": null,
                "receivingStarted": false,
                "receiveDiscrepancyReason": null,
                "receiveMemo": null,
                "version": 4,
                "lines": [
                  { "lineNo": 1, "sku": "OIL-FLT-001", "name": "오일필터", "unit": "EA", "unitPrice": 3200, "quantity": 10, "priority": "URGENT", "receivedQuantity": null },
                  { "lineNo": 2, "sku": "BRK-PAD-FR-001", "name": "브레이크 패드 (전륜)", "unit": "SET", "unitPrice": 38500, "quantity": 2, "priority": "NORMAL", "receivedQuantity": null }
                ]
              },
              "error": null
            }""";

    String RECEIVE_RESPONSE = """
            {
              "success": true,
              "data": {
                "soNumber": "SO-2026-0001",
                "branchCode": "WH-BR-001",
                "status": "RECEIVED",
                "urgent": true,
                "note": "정비 대기 차량 2대",
                "requestedBy": "BR001",
                "requestedByName": "이상철",
                "requestedAt": "2026-12-09T10:30:00",
                "requestedDeliveryDate": "2026-12-16",
                "totalQuantity": null,
                "totalAmount": 109000,
                "cancelledBy": null,
                "cancelledByName": null,
                "cancelledAt": null,
                "cancelReason": null,
                "cancelledBySide": null,
                "hqCancelStarted": false,
                "approvedBy": "HQ002",
                "approvedByName": "박철수",
                "approvedAt": "2026-12-09T15:00:00",
                "rejectedBy": null,
                "rejectedByName": null,
                "rejectedAt": null,
                "rejectReason": null,
                "fromWarehouseCode": "WH-HQ-001",
                "shippedBy": "HQ003",
                "shippedByName": "최민수",
                "shippedAt": "2026-12-10T09:00:00",
                "shippedDate": "2026-12-10",
                "trackingNumber": "6123-4567-8901",
                "shipMemo": "오후 자체 트럭 배송",
                "receivedBy": "BR001",
                "receivedByName": "이상철",
                "receivedAt": "2026-12-11T10:00:00",
                "receivingStarted": true,
                "receiveDiscrepancyReason": "DAMAGED",
                "receiveMemo": "박스 모서리 파손",
                "version": 6,
                "lines": [
                  { "lineNo": 1, "sku": "OIL-FLT-001", "name": "오일필터", "unit": "EA", "unitPrice": 3200, "quantity": 10, "priority": "URGENT", "receivedQuantity": 10 },
                  { "lineNo": 2, "sku": "BRK-PAD-FR-001", "name": "브레이크 패드 (전륜)", "unit": "SET", "unitPrice": 38500, "quantity": 2, "priority": "NORMAL", "receivedQuantity": 1 }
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
                "totalPages": 1,
                "statusCounts": {
                  "all": 1,
                  "draft": 0,
                  "requested": 1,
                  "approving": 0,
                  "approved": 0,
                  "rejected": 0,
                  "shipped": 0,
                  "received": 0,
                  "cancelled": 0
                }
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

    String SALES_ORDER_INVALID_STATUS = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "SALES_ORDER_INVALID_STATUS",
                "message": "현재 요청서 상태에서는 할 수 없는 작업입니다."
              }
            }""";

    String CONCURRENT_MODIFICATION = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "CONCURRENT_MODIFICATION",
                "message": "다른 사용자가 먼저 수정했습니다. 새로고침 후 다시 시도해 주세요."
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

    String SALES_ORDER_RESERVATION_INVALID = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "SALES_ORDER_RESERVATION_INVALID",
                "message": "재고 예약을 찾을 수 없거나 해제되어 출고할 수 없습니다. 관리자에게 문의해 주세요."
              }
            }""";

    String INVENTORY_SERVICE_UNAVAILABLE = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "INVENTORY_SERVICE_UNAVAILABLE",
                "message": "재고 처리 결과를 확인하지 못했습니다. 잠시 후 다시 시도해 주세요."
              }
            }""";

    String SALES_ORDER_APPROVING = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "SALES_ORDER_APPROVING",
                "message": "승인 처리 중인 요청서는 취소하거나 반려할 수 없습니다. 승인을 다시 진행해 주세요."
              }
            }""";

    String SALES_ORDER_INSUFFICIENT_STOCK = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "SALES_ORDER_INSUFFICIENT_STOCK",
                "message": "본사 창고의 가용 재고가 부족합니다."
              }
            }""";

    String INVALID_SUPPLY_WAREHOUSE = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "INVALID_SUPPLY_WAREHOUSE",
                "message": "지점 창고나 공급 본사 창고가 사용 중이 아니어서 처리할 수 없습니다."
              }
            }""";

    String SALES_ORDER_RESERVATION_RELEASED = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "SALES_ORDER_RESERVATION_RELEASED",
                "message": "이 요청서의 재고 예약이 이미 해제되어 승인할 수 없습니다. 반려해 주세요."
              }
            }""";

    String SALES_ORDER_STILL_APPROVING = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "SALES_ORDER_STILL_APPROVING",
                "message": "재고가 부족하거나 창고를 쓸 수 없어 승인하지 못했습니다. 같은 요청서의 다른 승인 요청이 아직 처리 중이거나 결과를 알 수 없어 승인 처리 중으로 남겨 두었습니다. 잠시 후 상태를 확인하고, 승인 처리 중이면 재고가 채워진 뒤 다시 승인해 주세요."
              }
            }""";

    String SALES_ORDER_ARRIVAL_MISMATCH = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "SALES_ORDER_ARRIVAL_MISMATCH",
                "message": "처음 도착 확인한 수량·차이 사유·메모와 다릅니다. 처음과 같은 내용으로 다시 확인하거나 처음 확인한 직원에게 문의해 주세요."
              }
            }""";

    String SALES_ORDER_ARRIVAL_REJECTED = """
            {
              "success": false,
              "data": null,
              "error": {
                "code": "SALES_ORDER_ARRIVAL_REJECTED",
                "message": "출고 기록과 맞지 않아 지점 재고에 반영하지 못했습니다. 도착 수량을 확인해 다시 도착 확인하거나 관리자에게 문의해 주세요."
              }
            }""";
}