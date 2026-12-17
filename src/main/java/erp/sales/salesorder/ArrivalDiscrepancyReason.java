package erp.sales.salesorder;

// 도착 수량이 출고 수량과 다른 이유 (화면 SO-06 차이 사유)
// MISSING(배송 누락), DAMAGED(파손), OTHER(기타, 메모 필수)
public enum ArrivalDiscrepancyReason {
    MISSING,
    DAMAGED,
    OTHER
}