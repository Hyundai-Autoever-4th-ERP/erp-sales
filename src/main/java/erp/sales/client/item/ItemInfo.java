package erp.sales.client.item;

import java.math.BigDecimal;

// Item 서비스에서 받아 오는 부품 정보 (발주 작성 시 이름·단가 스냅샷과 활성 여부 확인에 사용)
public record ItemInfo(String sku, String name, String unit, BigDecimal unitPrice, boolean active) {
}