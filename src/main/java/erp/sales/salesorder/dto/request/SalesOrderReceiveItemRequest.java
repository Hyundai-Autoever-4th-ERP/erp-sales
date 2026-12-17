package erp.sales.salesorder.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

// 도착 확인의 품목 한 줄 (SKU별 실제로 도착한 수량)
public record SalesOrderReceiveItemRequest(
        @Schema(description = "부품 SKU (요청서 품목의 SKU)", example = "OIL-FLT-001")
        @NotBlank
        String sku,
        @Schema(description = "도착 수량 (0 이상, 출고 수량 이하)", example = "10")
        @NotNull @PositiveOrZero
        Integer receivedQuantity
) {
}