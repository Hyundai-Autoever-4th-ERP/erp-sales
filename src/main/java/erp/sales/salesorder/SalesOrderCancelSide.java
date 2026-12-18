package erp.sales.salesorder;

// 요청서를 취소한 쪽
// BRANCH: 지점이 승인 전(DRAFT, REQUESTED) 요청서를 취소
// HQ: 본사가 승인(APPROVED)된 요청서를 출고 전에 취소
public enum SalesOrderCancelSide {
    BRANCH,
    HQ
}