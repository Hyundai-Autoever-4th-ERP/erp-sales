package erp.sales.salesorder.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

// 발주 요청서 KPI 요약 (SO-01 본사·SO-04 지점 상단 카드, 요청일 기간은 목록과 같은 기준)
public record SalesOrderKpiResponse(
        @Schema(description = "전체 (작성 중·거절·취소 제외, 승인 처리 중 포함)", example = "6")
        long activeTotal,
        @Schema(description = "승인 대기 (REQUESTED)", example = "2")
        long requested,
        @Schema(description = "출고 대기 (APPROVED)", example = "1")
        long approved,
        @Schema(description = "배송 중, 지점 화면의 도착 대기 (SHIPPED)", example = "2")
        long shipped,
        @Schema(description = "지연 (도착 희망일이 오늘 이전인데 아직 도착하지 않음, 승인 처리 중 포함)", example = "2")
        long delayed
) {
}