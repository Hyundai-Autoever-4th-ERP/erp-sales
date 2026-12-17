package erp.sales.salesorder.dto.request;

import erp.sales.salesorder.ArrivalDiscrepancyReason;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

// 요청서 도착 확인 요청
public record SalesOrderReceiveRequest(
        @Schema(description = "화면을 열 때 받은 요청서 버전 (상세 응답의 version, 서버 버전과 다르면 409)", example = "5")
        @NotNull
        Long version,
        @Schema(description = "품목별 도착 수량 (요청서의 모든 품목을 한 줄씩, 같은 SKU를 두 줄 보내면 400)")
        @NotEmpty @Valid
        List<@NotNull SalesOrderReceiveItemRequest> items,
        @Schema(description = "차이 사유 (출고 수량과 다르게 도착한 품목이 있으면 필수, 모두 같으면 보내지 않는다. MISSING: 배송 누락, DAMAGED: 파손, OTHER: 기타)",
                example = "DAMAGED", nullable = true)
        ArrivalDiscrepancyReason discrepancyReason,
        @Schema(description = "메모 (500자 이하, 차이 사유가 OTHER면 필수)", example = "박스 모서리 파손", nullable = true)
        @Size(max = 500)
        String memo
) {
}