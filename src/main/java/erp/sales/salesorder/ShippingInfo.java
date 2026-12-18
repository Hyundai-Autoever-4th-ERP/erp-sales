package erp.sales.salesorder;

import java.time.LocalDate;

// 출고할 때 본사가 입력하는 값: 실제 출고한 날, 송장번호, 출고 메모
public record ShippingInfo(LocalDate shippedDate, String trackingNumber, String memo) {
}