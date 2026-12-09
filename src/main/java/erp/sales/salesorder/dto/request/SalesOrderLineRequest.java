package erp.sales.salesorder.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

// 요청서 작성의 품목 한 줄 (부품명·단가는 서버가 Item에서 가져와 채운다)
public record SalesOrderLineRequest(
        // Item 일괄 조회가 쉼표로 SKU를 구분하므로 쉼표가 들어간 SKU는 받지 않는다
        @Schema(description = "부품 SKU (쉼표 불가)", example = "OIL-FLT-001")
        @NotBlank @Size(max = 80) @Pattern(regexp = "[^,]*")
        String sku,
        @Schema(description = "요청 수량 (1 이상 정수)", example = "10")
        @NotNull @Positive
        Integer quantity
) {
}