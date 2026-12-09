package erp.sales.salesorder;

import erp.sales.salesorder.dto.response.SalesOrderKpiResponse;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Optional;

public interface SalesOrderRepository extends JpaRepository<SalesOrder, Long> {

    // 상세 조회: 품목을 한 번의 쿼리로 같이 가져온다 (LAZY라 따로 조회하면 쿼리가 2번 나간다)
    @EntityGraph(attributePaths = "lines")
    Optional<SalesOrder> findDetailBySoNumber(String soNumber);

    // 해당 연도 요청 번호 순번 중 가장 큰 값 (예: SO-2026-0007 → 7, 없으면 빈 값)
    // 문자열로 비교하면 "9999"가 "10000"보다 크게 잡히므로 뒤쪽 순번을 숫자로 바꿔 비교한다
    @Query("""
            select max(cast(substring(so.soNumber, :sequenceStart) as Integer))
            from SalesOrder so
            where so.soNumber like :prefix
            """)
    Optional<Integer> findMaxSoSequence(@Param("prefix") String prefix,
                                        @Param("sequenceStart") int sequenceStart);

    // KPI 요약: 조건마다 해당하는 행만 세서, 한 번의 쿼리로 카드 숫자를 만든다
    // branchCode가 null이면 전체 지점
    @Query("""
            select new erp.sales.salesorder.dto.response.SalesOrderKpiResponse(
                count(case when so.status <> erp.sales.salesorder.SalesOrderStatus.REJECTED then 1 end),
                count(case when so.status = erp.sales.salesorder.SalesOrderStatus.REQUESTED then 1 end),
                count(case when so.status = erp.sales.salesorder.SalesOrderStatus.APPROVED then 1 end),
                count(case when so.status = erp.sales.salesorder.SalesOrderStatus.SHIPPED then 1 end),
                count(case when so.status in (erp.sales.salesorder.SalesOrderStatus.REQUESTED,
                                              erp.sales.salesorder.SalesOrderStatus.APPROVED,
                                              erp.sales.salesorder.SalesOrderStatus.SHIPPED)
                                and so.requestedDeliveryDate < :today then 1 end))
            from SalesOrder so
            where (:branchCode is null or so.branchCode = :branchCode)
            """)
    SalesOrderKpiResponse summarize(@Param("branchCode") String branchCode, @Param("today") LocalDate today);
}