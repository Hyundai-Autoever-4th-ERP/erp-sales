package erp.sales.salesorder.dto.response;

import erp.sales.salesorder.SalesOrderLine;
import erp.sales.salesorder.SalesOrderPriority;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

// 요청서 상세의 품목 한 줄
public record SalesOrderLineResponse(
        @Schema(description = "라인 번호 (1부터)", example = "1")
        int lineNo,
        @Schema(description = "부품 SKU", example = "OIL-FLT-001")
        String sku,
        @Schema(description = "부품명 (작성 시점 이름)", example = "오일필터")
        String name,
        @Schema(description = "단위 (작성 시점 Item 단위, 예: EA·SET)", example = "EA", nullable = true)
        String unit,
        @Schema(description = "단가 (작성 시점 단가)", example = "3200")
        BigDecimal unitPrice,
        @Schema(description = "요청 수량", example = "10")
        int quantity,
        @Schema(description = "우선순위 (URGENT: 긴급, NORMAL: 일반)", example = "NORMAL")
        SalesOrderPriority priority
) {

    public static SalesOrderLineResponse from(SalesOrderLine line) {
        return new SalesOrderLineResponse(line.getLineNo(), line.getSku(), line.getNameSnapshot(),
                line.getUnitSnapshot(), line.getUnitPriceSnapshot(), line.getQuantity(), line.getPriority());
    }
}