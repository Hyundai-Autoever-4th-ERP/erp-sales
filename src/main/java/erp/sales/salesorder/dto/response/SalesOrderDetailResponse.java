package erp.sales.salesorder.dto.response;

import erp.sales.salesorder.ArrivalDiscrepancyReason;
import erp.sales.salesorder.SalesOrder;
import erp.sales.salesorder.SalesOrderCancelSide;
import erp.sales.salesorder.SalesOrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

// 요청서 상세 (헤더 + 품목 목록). 작성 API의 응답으로도 쓴다
public record SalesOrderDetailResponse(
        @Schema(description = "요청 번호", example = "SO-2026-0001")
        String soNumber,
        @Schema(description = "요청 지점 코드 (지점 창고 코드)", example = "WH-BR-001")
        String branchCode,
        @Schema(description = "상태 (DRAFT: 작성 중, REQUESTED: 승인 대기, APPROVING: 승인 처리 중, APPROVED: 출고 대기, REJECTED: 거절, SHIPPED: 배송 중, RECEIVED: 도착, CANCELLED: 취소)", example = "REQUESTED")
        SalesOrderStatus status,
        @Schema(description = "긴급 요청서 여부 (긴급 품목이 하나라도 있으면 true)", example = "true")
        boolean urgent,
        @Schema(description = "비고", example = "정비 대기 차량 2대", nullable = true)
        String note,
        @Schema(description = "요청자 사번", example = "BR001")
        String requestedBy,
        @Schema(description = "요청자 이름 (요청 시점 이름)", example = "이상철")
        String requestedByName,
        @Schema(description = "요청 시각", example = "2026-12-09T10:30:00")
        LocalDateTime requestedAt,
        @Schema(description = "도착 희망일", example = "2026-12-16")
        LocalDate requestedDeliveryDate,
        @Schema(description = "총 요청 수량 (품목 단위가 모두 같을 때만, 단위가 섞이면 null → 화면 '–')", example = "12", nullable = true)
        Long totalQuantity,
        @Schema(description = "총 금액 (품목별 단가 × 수량 합계)", example = "109000")
        BigDecimal totalAmount,
        @Schema(description = "취소자 사번 (취소 전에는 null)", example = "BR001", nullable = true)
        String cancelledBy,
        @Schema(description = "취소자 이름 (취소 시점 이름, 취소 전에는 null)", example = "이상철", nullable = true)
        String cancelledByName,
        @Schema(description = "취소 시각 (취소 전에는 null)", example = "2026-12-11T14:00:00", nullable = true)
        LocalDateTime cancelledAt,
        @Schema(description = "취소 사유 (취소 전에는 null)", example = "중복 요청으로 취소", nullable = true)
        String cancelReason,
        @Schema(description = "취소한 쪽 (BRANCH 지점 취소, HQ 본사 취소, 취소 전에는 null)", example = "BRANCH", nullable = true)
        SalesOrderCancelSide cancelledBySide,
        @Schema(description = "본사 취소를 시작했는지 (true이고 APPROVED면 재고 해제 결과를 기다리는 중이라 출고할 수 없고, 다시 본사 취소하면 된다)", example = "false")
        boolean hqCancelStarted,
        @Schema(description = "승인자 사번 (승인 전에는 null)", example = "HQ002", nullable = true)
        String approvedBy,
        @Schema(description = "승인자 이름 (승인 시점 이름, 승인 전에는 null)", example = "박철수", nullable = true)
        String approvedByName,
        @Schema(description = "승인 시각 (승인 전에는 null)", example = "2026-12-11T15:00:00", nullable = true)
        LocalDateTime approvedAt,
        @Schema(description = "반려자 사번 (반려 전에는 null)", example = "HQ002", nullable = true)
        String rejectedBy,
        @Schema(description = "반려자 이름 (반려 시점 이름, 반려 전에는 null)", example = "박철수", nullable = true)
        String rejectedByName,
        @Schema(description = "반려 시각 (반려 전에는 null)", example = "2026-12-11T15:00:00", nullable = true)
        LocalDateTime rejectedAt,
        @Schema(description = "반려 사유 (반려 전에는 null)", example = "본사 재고 부족으로 다음 주에 다시 요청해 주세요", nullable = true)
        String rejectReason,
        @Schema(description = "출고 본사 창고 코드 (승인할 때 재고를 잡은 창고, 승인 처리 전에는 null)", example = "WH-HQ-001", nullable = true)
        String fromWarehouseCode,
        @Schema(description = "출고자 사번 (처음 출고를 누른 사람, 출고 전에는 null)", example = "HQ003", nullable = true)
        String shippedBy,
        @Schema(description = "출고자 이름 (출고 시점 이름, 출고 전에는 null)", example = "최민수", nullable = true)
        String shippedByName,
        @Schema(description = "출고 시각 (처음 출고를 누른 시각, 출고 전에는 null)", example = "2026-12-12T09:00:00", nullable = true)
        LocalDateTime shippedAt,
        @Schema(description = "출고 일자 (출고할 때 입력한 실제 출고한 날, 출고 전에는 null)", example = "2026-12-12", nullable = true)
        LocalDate shippedDate,
        @Schema(description = "송장번호 (출고할 때 입력, 없거나 출고 전에는 null)", example = "6123-4567-8901", nullable = true)
        String trackingNumber,
        @Schema(description = "출고 메모 (출고할 때 입력, 없거나 출고 전에는 null)", example = "오후 자체 트럭 배송", nullable = true)
        String shipMemo,
        @Schema(description = "수령자 사번 (지점에서 처음 도착 확인을 누른 사람, 도착 전에는 null)", example = "BR001", nullable = true)
        String receivedBy,
        @Schema(description = "수령자 이름 (도착 확인 시점 이름, 도착 전에는 null)", example = "이상철", nullable = true)
        String receivedByName,
        @Schema(description = "수령 시각 (처음 도착 확인을 누른 시각, 도착 전에는 null)", example = "2026-12-13T10:00:00", nullable = true)
        LocalDateTime receivedAt,
        @Schema(description = "도착 확인을 시작했는지 (true인데 상태가 SHIPPED면 지점 재고 반영 결과를 받지 못한 것이므로, 아래 검수 내용 그대로 다시 도착 확인한다)",
                example = "true")
        boolean receivingStarted,
        @Schema(description = "도착 차이 사유 (출고 수량과 다르게 도착한 품목이 있을 때, MISSING: 배송 누락, DAMAGED: 파손, OTHER: 기타. 도착 확인 전이나 차이가 없으면 null)",
                example = "DAMAGED", nullable = true)
        ArrivalDiscrepancyReason receiveDiscrepancyReason,
        @Schema(description = "도착 메모 (도착 확인 전이나 메모가 없으면 null)", example = "박스 모서리 파손", nullable = true)
        String receiveMemo,
        @Schema(description = "요청서 버전 (수정·제출·취소할 때 그대로 보내고, 성공하면 응답의 새 버전으로 바꾼다)", example = "0")
        Long version,
        @Schema(description = "품목 목록 (라인 번호 순)")
        List<SalesOrderLineResponse> lines
) {

        public static SalesOrderDetailResponse from(SalesOrder salesOrder) {
                // 출고를 시작했지만 재고 확정 전(APPROVED)이면 출고자를 보여 주지 않는다
                boolean shipped = salesOrder.getStatus() == SalesOrderStatus.SHIPPED
                        || salesOrder.getStatus() == SalesOrderStatus.RECEIVED;
                // 도착 확인을 시작했지만 지점 재고 반영 전(SHIPPED)이면 수령자를 보여 주지 않는다
                boolean received = salesOrder.getStatus() == SalesOrderStatus.RECEIVED;
                // 검수 내용(도착 수량·차이 사유·메모)은 도착 확인을 시작하면 바로 보여 준다
                // (지점 재고 반영 결과를 받지 못했을 때 다른 직원이 처음과 같은 내용으로 다시 확인할 수 있게)
                boolean receivingStarted = salesOrder.isReceivingStarted();
                // 본사 취소를 시작했지만 재고 해제 전(APPROVED)이면 취소자·사유를 보여 주지 않는다
                boolean cancelled = salesOrder.getStatus() == SalesOrderStatus.CANCELLED;
                return new SalesOrderDetailResponse(
                        salesOrder.getSoNumber(),
                        salesOrder.getBranchCode(),
                        salesOrder.getStatus(),
                        salesOrder.isUrgent(),
                        salesOrder.getNote(),
                        salesOrder.getRequestedBy(),
                        salesOrder.getRequestedByName(),
                        salesOrder.getRequestedAt(),
                        salesOrder.getRequestedDeliveryDate(),
                        salesOrder.getTotalQuantity(),
                        salesOrder.getTotalAmount(),
                        cancelled ? salesOrder.getCancelledBy() : null,
                        cancelled ? salesOrder.getCancelledByName() : null,
                        cancelled ? salesOrder.getCancelledAt() : null,
                        cancelled ? salesOrder.getCancelReason() : null,
                        cancelled ? salesOrder.getCancelledBySide() : null,
                        salesOrder.isHqCancelStarted(),
                        salesOrder.getApprovedBy(),
                        salesOrder.getApprovedByName(),
                        salesOrder.getApprovedAt(),
                        salesOrder.getRejectedBy(),
                        salesOrder.getRejectedByName(),
                        salesOrder.getRejectedAt(),
                        salesOrder.getRejectReason(),
                        salesOrder.getFromWarehouseCode(),
                        shipped ? salesOrder.getShippedBy() : null,
                        shipped ? salesOrder.getShippedByName() : null,
                        shipped ? salesOrder.getShippedAt() : null,
                        shipped ? salesOrder.getShippedDate() : null,
                        shipped ? salesOrder.getTrackingNumber() : null,
                        shipped ? salesOrder.getShipMemo() : null,
                        received ? salesOrder.getReceivedBy() : null,
                        received ? salesOrder.getReceivedByName() : null,
                        received ? salesOrder.getReceivedAt() : null,
                        receivingStarted,
                        receivingStarted ? salesOrder.getReceiveDiscrepancyReason() : null,
                        receivingStarted ? salesOrder.getReceiveMemo() : null,
                        salesOrder.getVersion(),
                        salesOrder.getLines().stream().map(line -> SalesOrderLineResponse.from(line, receivingStarted)).toList());
        }
}