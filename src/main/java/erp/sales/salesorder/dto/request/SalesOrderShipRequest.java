package erp.sales.salesorder.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

// 요청서 출고 요청
public record SalesOrderShipRequest(
        @Schema(description = "화면을 열 때 받은 요청서 버전 (상세 응답의 version, 서버 버전과 다르면 409)", example = "3")
        @NotNull
        Long version,
        @Schema(description = "실제 출고한 날 (오늘이거나 그 이전, 미래면 400)", example = "2026-12-12")
        @NotNull
        LocalDate shippedDate,
        @Schema(description = "송장번호 (선택, 50자 이하)", example = "6123-4567-8901", nullable = true)
        @Size(max = 50)
        String trackingNumber,
        @Schema(description = "출고 메모 (선택, 500자 이하)", example = "오후 자체 트럭 배송", nullable = true)
        @Size(max = 500)
        String shipMemo
) {
}