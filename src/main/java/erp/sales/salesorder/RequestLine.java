package erp.sales.salesorder;

import java.math.BigDecimal;

// 요청서 작성 시 품목 한 줄의 재료 (Item에서 조회한 작성 시점 부품명·단가 + 요청 수량)
public record RequestLine(String sku, String name, String unit, BigDecimal unitPrice, int quantity,
                          SalesOrderPriority priority) {
}