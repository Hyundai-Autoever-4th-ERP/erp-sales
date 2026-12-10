package erp.sales.salesorder;

// 품목 우선순위 (본사 처리 순서 신호, 화면 SO-05)
// URGENT(긴급), NORMAL(일반, 고르지 않으면 이 값)
public enum SalesOrderPriority {
    URGENT,
    NORMAL
}