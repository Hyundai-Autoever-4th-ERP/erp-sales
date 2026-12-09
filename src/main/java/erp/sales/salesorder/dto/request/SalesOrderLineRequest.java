package erp.sales.salesorder.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

// 요청서 작성의 품목 한 줄 (부품명·단가는 서버가 Item에서 가져와 채운다)
public record SalesOrderLineRequest(
        @Schema(description = "부품 SKU", example = "OIL-FLT-001")
        @NotBlank @Size(max = 80)
        String sku,
        @Schema(description = "요청 수량 (1 이상)", example = "10")
        @NotNull @Positive
        Integer quantity
) {
}