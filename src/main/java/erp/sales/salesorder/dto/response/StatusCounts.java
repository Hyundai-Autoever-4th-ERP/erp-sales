package erp.sales.salesorder.dto.response;

import erp.sales.salesorder.SalesOrderStatus;
import erp.sales.salesorder.SalesOrderStatusCount;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

// 상태 탭별 건수 (건수가 0인 상태도 0으로 내려준다)
public record StatusCounts(
        @Schema(description = "전체 탭 (승인 대기 + 승인 처리 중 + 출고 대기 + 배송 중 + 도착, 상태를 고르지 않은 목록과 같은 기준)", example = "6")
        long all,
        @Schema(description = "작성 중 (DRAFT, 지점 사용자에게만 보이고 본사는 항상 0)", example = "1")
        long draft,
        @Schema(description = "승인 대기 (REQUESTED)", example = "2")
        long requested,
        @Schema(description = "승인 처리 중 (APPROVING, 재고 예약 결과를 기다리는 요청서. 본사가 다시 승인하면 결과가 정해진다)", example = "0")
        long approving,
        @Schema(description = "출고 대기 (APPROVED)", example = "1")
        long approved,
        @Schema(description = "거절 (REJECTED)", example = "1")
        long rejected,
        @Schema(description = "배송 중 (SHIPPED)", example = "2")
        long shipped,
        @Schema(description = "도착 (RECEIVED)", example = "1")
        long received,
        @Schema(description = "취소 (CANCELLED)", example = "1")
        long cancelled
) {

    // 상태별 건수 쿼리 결과 → 탭별 건수
    public static StatusCounts from(List<SalesOrderStatusCount> counts) {
        Map<SalesOrderStatus, Long> byStatus = new EnumMap<>(SalesOrderStatus.class);
        counts.forEach(count -> byStatus.put(count.status(), count.count()));

        long requested = byStatus.getOrDefault(SalesOrderStatus.REQUESTED, 0L);
        long approving = byStatus.getOrDefault(SalesOrderStatus.APPROVING, 0L);
        long approved = byStatus.getOrDefault(SalesOrderStatus.APPROVED, 0L);
        long shipped = byStatus.getOrDefault(SalesOrderStatus.SHIPPED, 0L);
        long received = byStatus.getOrDefault(SalesOrderStatus.RECEIVED, 0L);

        return new StatusCounts(requested + approving + approved + shipped + received,
                byStatus.getOrDefault(SalesOrderStatus.DRAFT, 0L),
                requested, approving, approved,
                byStatus.getOrDefault(SalesOrderStatus.REJECTED, 0L),
                shipped, received,
                byStatus.getOrDefault(SalesOrderStatus.CANCELLED, 0L));
    }
}