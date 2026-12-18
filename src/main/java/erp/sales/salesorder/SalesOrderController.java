package erp.sales.salesorder;

import erp.sales.common.auth.AuthUser;
import erp.sales.common.response.ApiResult;
import erp.sales.salesorder.docs.SalesOrderApi;
import erp.sales.salesorder.dto.request.*;
import erp.sales.salesorder.dto.response.SalesOrderDetailResponse;
import erp.sales.salesorder.dto.response.SalesOrderKpiResponse;
import erp.sales.salesorder.dto.response.SalesOrderListResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;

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
        SalesOrderDetailResponse response = salesOrderService.createSalesOrder(request, user);
        return ResponseEntity.created(URI.create("/api/v1/sales-orders/" + response.soNumber()))
                .body(ApiResult.success(response));
    }

    // 목록 조회 (SO-01 본사·SO-04 지점) → delayed를 생략하면 지연 필터를 쓰지 않는다
    @Override
    public ApiResult<SalesOrderListResponse> getSalesOrders(
            AuthUser user, List<SalesOrderStatus> status, String branchCode, LocalDate from, LocalDate to,
            Boolean delayed, String keyword, Pageable pageable) {
        SalesOrderSearchCondition condition = new SalesOrderSearchCondition(
                status, branchCode, from, to, Boolean.TRUE.equals(delayed), keyword);
        return ApiResult.success(salesOrderService.getSalesOrders(condition, pageable, user));
    }

    // 상세 조회 (SO-02) → 지점 사용자는 자기 지점 요청서만
    @Override
    public ApiResult<SalesOrderDetailResponse> getSalesOrder(AuthUser user, String soNumber) {
        return ApiResult.success(salesOrderService.getSalesOrder(soNumber, user));
    }

    // KPI 요약 (SO-01·SO-04 상단 카드) → 요청일 기간은 목록과 같은 규칙
    @Override
    public ApiResult<SalesOrderKpiResponse> getKpi(AuthUser user, LocalDate from, LocalDate to) {
        return ApiResult.success(salesOrderService.getKpi(from, to, user));
    }

    // 임시저장 (SO-05) → 요청 지점·요청자는 로그인 사용자, 201 Created + Location 헤더 + 상세 응답
    @Override
    public ResponseEntity<ApiResult<SalesOrderDetailResponse>> createDraft(
            AuthUser user, SalesOrderCreateRequest request) {
        SalesOrderDetailResponse response = salesOrderService.createDraft(request, user);
        return ResponseEntity.created(URI.create("/api/v1/sales-orders/" + response.soNumber()))
                .body(ApiResult.success(response));
    }

    // 초안 수정 (SO-05) → 자기 지점의 작성 중(DRAFT) 요청서만
    @Override
    public ApiResult<SalesOrderDetailResponse> updateDraft(
            AuthUser user, String soNumber, SalesOrderUpdateRequest request) {
        return ApiResult.success(salesOrderService.updateDraft(soNumber, request, user));
    }

    // 제출 → DRAFT에서 REQUESTED로
    @Override
    public ApiResult<SalesOrderDetailResponse> submitSalesOrder(
            AuthUser user, String soNumber, SalesOrderSubmitRequest request) {
        return ApiResult.success(salesOrderService.submitSalesOrder(soNumber, request.version(), user));
    }

    // 취소 → 승인 전(DRAFT, REQUESTED) 요청서만, 사유 필수
    @Override
    public ApiResult<SalesOrderDetailResponse> cancelSalesOrder(
            AuthUser user, String soNumber, SalesOrderCancelRequest request) {
        return ApiResult.success(salesOrderService.cancelSalesOrder(soNumber, request.version(), request.reason(), user));
    }

    // 승인 → 관리자·본사 매니저만, 승인 대기(REQUESTED) 요청서만
    @Override
    public ApiResult<SalesOrderDetailResponse> approveSalesOrder(AuthUser user, String soNumber) {
        return ApiResult.success(salesOrderService.approveSalesOrder(soNumber, user));
    }

    // 반려 → 관리자·본사 매니저만, 승인 대기(REQUESTED) 요청서만, 사유 필수
    @Override
    public ApiResult<SalesOrderDetailResponse> rejectSalesOrder(
            AuthUser user, String soNumber, SalesOrderRejectRequest request) {
        return ApiResult.success(salesOrderService.rejectSalesOrder(soNumber, request.reason(), user));
    }

    // 본사 취소 → 관리자·본사 매니저만, 승인(APPROVED)된 출고 전 요청서만, 사유 필수, 본사 창고 재고 예약 해제
    @Override
    public ApiResult<SalesOrderDetailResponse> hqCancelSalesOrder(
            AuthUser user, String soNumber, SalesOrderCancelRequest request) {
        return ApiResult.success(salesOrderService.hqCancelSalesOrder(soNumber, request.version(), request.reason(), user));
    }

    // 출고 → 관리자·본사 매니저·본사 직원만, 승인(APPROVED) 요청서만, 본사 창고 재고 차감
    @Override
    public ApiResult<SalesOrderDetailResponse> shipSalesOrder(
            AuthUser user, String soNumber, SalesOrderShipRequest request) {
        ShippingInfo shipping = new ShippingInfo(request.shippedDate(), request.trackingNumber(), request.shipMemo());
        return ApiResult.success(salesOrderService.shipSalesOrder(soNumber, request.version(), shipping, user));
    }

    // 도착 확인 → 지점 사용자만, 자기 지점의 출고(SHIPPED) 요청서만, 지점 창고 재고 증가
    @Override
    public ApiResult<SalesOrderDetailResponse> receiveSalesOrder(
            AuthUser user, String soNumber, SalesOrderReceiveRequest request) {
        return ApiResult.success(salesOrderService.receiveSalesOrder(soNumber, request, user));
    }
}