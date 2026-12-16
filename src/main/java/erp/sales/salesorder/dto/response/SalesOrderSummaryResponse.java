package erp.sales.salesorder.dto.response;

import erp.sales.salesorder.SalesOrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

// 발주 요청서 목록의 한 줄 (리포지토리 쿼리가 이 생성자로 바로 만든다)
public record SalesOrderSummaryResponse(
        @Schema(description = "요청 번호", example = "SO-2026-0001")
        String soNumber,
        @Schema(description = "요청 지점 코드", example = "WH-BR-001")
        String branchCode,
        @Schema(description = "상태 (REQUESTED: 승인 대기, APPROVING: 승인 처리 중, APPROVED: 출고 대기, REJECTED: 거절, SHIPPED: 배송 중, RECEIVED: 도착)", example = "REQUESTED")
        SalesOrderStatus status,
        @Schema(description = "긴급 요청서 여부", example = "true")
        boolean urgent,
        @Schema(description = "지연 여부 (도착 희망일이 오늘 이전인데 아직 도착하지 않음)", example = "false")
        boolean delayed,
        @Schema(description = "품목 수", example = "2")
        int lineCount,
        @Schema(description = "총 요청 수량 (품목 단위가 모두 같을 때만, 단위가 섞이면 null → 화면 '–')", example = "12", nullable = true)
        Long totalQuantity,
        @Schema(description = "총 금액", example = "109000")
        BigDecimal totalAmount,
        @Schema(description = "요청자 사번", example = "BR001")
        String requestedBy,
        @Schema(description = "요청자 이름 (요청 시점 이름)", example = "이상철")
        String requestedByName,
        @Schema(description = "요청 시각", example = "2026-12-09T10:30:00")
        LocalDateTime requestedAt,
        @Schema(description = "도착 희망일", example = "2026-12-16")
        LocalDate requestedDeliveryDate
) {
}