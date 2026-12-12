package erp.sales.salesorder;

// 상태별 건수 쿼리의 한 줄 (예: REQUESTED, 3)
public record SalesOrderStatusCount(
        SalesOrderStatus status,
        long count
) {
}