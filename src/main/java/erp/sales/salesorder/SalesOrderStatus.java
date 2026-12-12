package erp.sales.salesorder;

// 지점 발주 요청서 상태
// REQUESTED(승인 대기) → APPROVED(승인, 출고 대기) → SHIPPED(출고, 배송 중) → RECEIVED(지점 도착)
// REQUESTED → REJECTED(반려)
// DRAFT(작성 중) → REQUESTED(제출)
// DRAFT, REQUESTED → CANCELLED(지점 취소)
public enum SalesOrderStatus {
    DRAFT,
    REQUESTED,
    APPROVED,
    REJECTED,
    SHIPPED,
    RECEIVED,
    CANCELLED
}