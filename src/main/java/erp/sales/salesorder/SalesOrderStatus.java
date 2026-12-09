package erp.sales.salesorder;

// 지점 발주 요청서 상태
// REQUESTED(승인 대기) → APPROVED(승인, 출고 대기) → SHIPPED(출고, 배송 중) → RECEIVED(지점 도착)
// REQUESTED → REJECTED(거절)
public enum SalesOrderStatus {
    REQUESTED,
    APPROVED,
    REJECTED,
    SHIPPED,
    RECEIVED
}