package erp.sales.salesorder;

import erp.sales.common.auth.AuthUser;
import erp.sales.common.response.ApiResult;
import erp.sales.salesorder.docs.SalesOrderApi;
import erp.sales.salesorder.dto.request.SalesOrderCreateRequest;
import erp.sales.salesorder.dto.response.SalesOrderDetailResponse;
import erp.sales.salesorder.dto.response.SalesOrderKpiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

// @Controller + @ResponseBody
@RestController
@RequiredArgsConstructor
public class SalesOrderController implements SalesOrderApi {

    // 생성자 주입
    private final SalesOrderService salesOrderService;

    // 작성 (SO-05) → 요청 지점·요청자는 로그인 사용자, 201 Created + Location 헤더 + 상세 응답
    @Override
    public ResponseEntity<ApiResult<SalesOrderDetailResponse>> createSalesOrder(
            AuthUser user, SalesOrderCreateRequest request) {
        SalesOrderDetailResponse response = salesOrderService.createSalesOrder(
                request, user.tenancyCode(), user.employeeNumber(), user.name());
        return ResponseEntity.created(URI.create("/api/v1/sales-orders/" + response.soNumber()))
                .body(ApiResult.success(response));
    }

    // 상세 조회 (SO-02) → 지점 사용자는 자기 지점 요청서만
    @Override
    public ApiResult<SalesOrderDetailResponse> getSalesOrder(AuthUser user, String soNumber) {
        return ApiResult.success(salesOrderService.getSalesOrder(soNumber, user));
    }

    // KPI 요약 (SO-01·SO-04 상단 카드)
    @Override
    public ApiResult<SalesOrderKpiResponse> getKpi(AuthUser user) {
        return ApiResult.success(salesOrderService.getKpi(user));
    }
}