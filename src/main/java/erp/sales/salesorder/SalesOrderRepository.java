package erp.sales.salesorder;

import erp.sales.salesorder.dto.response.SalesOrderKpiResponse;
import erp.sales.salesorder.dto.response.SalesOrderSummaryResponse;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface SalesOrderRepository extends JpaRepository<SalesOrder, Long> {

    // 목록 검색 조건 (목록과 전체 건수가 같이 쓴다)
    // 검색어 패턴의 \는 이스케이프 문자 (사용자가 입력한 %, _를 글자 그대로 찾는다)
    String SEARCH_FILTER = """
            where (:branchCode is null or so.branchCode = :branchCode)
              and so.status in :statuses
              and so.requestedAt >= :from
              and so.requestedAt < :to
              and (:delayedOnly = false
                   or (so.status in (erp.sales.salesorder.SalesOrderStatus.REQUESTED,
                                     erp.sales.salesorder.SalesOrderStatus.APPROVED,
                                     erp.sales.salesorder.SalesOrderStatus.SHIPPED)
                       and so.requestedDeliveryDate < :today))
              and (:pattern is null
                   or lower(so.soNumber) like :pattern escape '\\'
                   or lower(so.branchCode) like :pattern escape '\\'
                   or exists (select 1 from SalesOrderLine l
                              where l.salesOrder = so
                                and (lower(l.sku) like :pattern escape '\\'
                                     or lower(l.nameSnapshot) like :pattern escape '\\')))
            """;

    // 상세 조회: 품목을 한 번의 쿼리로 같이 가져온다 (LAZY라 따로 조회하면 쿼리가 2번 나간다)
    @EntityGraph(attributePaths = "lines")
    Optional<SalesOrder> findDetailBySoNumber(String soNumber);

    // 수정·제출·취소용 조회: 읽는 순간 요청서 버전을 올려 두어, 같은 요청서를 동시에 바꾸면 늦게 커밋한 쪽이 409
    // (품목만 바뀌고 헤더 값이 그대로여도 충돌을 감지하려고 버전을 강제로 올린다)
    @Lock(LockModeType.OPTIMISTIC_FORCE_INCREMENT)
    Optional<SalesOrder> findForUpdateBySoNumber(String soNumber);

    // 해당 연도 요청 번호 순번 중 가장 큰 값 (예: SO-2026-0007 → 7, 없으면 빈 값)
    // 문자열로 비교하면 "9999"가 "10000"보다 크게 잡히므로 뒤쪽 순번을 숫자로 바꿔 비교한다
    @Query("""
            select max(cast(substring(so.soNumber, :sequenceStart) as Integer))
            from SalesOrder so
            where so.soNumber like :prefix
            """)
    Optional<Integer> findMaxSoSequence(@Param("prefix") String prefix,
                                        @Param("sequenceStart") int sequenceStart);

    // 목록 검색: 긴급·지연은 헤더 값으로 계산하고 품목 수는 서브쿼리로 세서, 한 번의 쿼리로 목록 DTO를 만든다
    @Query(value = """
            select new erp.sales.salesorder.dto.response.SalesOrderSummaryResponse(
                so.soNumber, so.branchCode, so.status,
                case when so.priority = erp.sales.salesorder.SalesOrderPriority.URGENT then true else false end,
                case when so.status in (erp.sales.salesorder.SalesOrderStatus.REQUESTED,
                                        erp.sales.salesorder.SalesOrderStatus.APPROVED,
                                        erp.sales.salesorder.SalesOrderStatus.SHIPPED)
                          and so.requestedDeliveryDate < :today then true else false end,
                size(so.lines), so.totalQuantity, so.totalAmount,
                so.requestedBy, so.requestedByName, so.requestedAt, so.requestedDeliveryDate)
            from SalesOrder so
            """ + SEARCH_FILTER,
            countQuery = """
            select count(so)
            from SalesOrder so
            """ + SEARCH_FILTER)
    Page<SalesOrderSummaryResponse> search(@Param("branchCode") String branchCode,
                                           @Param("statuses") List<SalesOrderStatus> statuses,
                                           @Param("from") LocalDateTime from,
                                           @Param("to") LocalDateTime to,
                                           @Param("delayedOnly") boolean delayedOnly,
                                           @Param("today") LocalDate today,
                                           @Param("pattern") String pattern,
                                           Pageable pageable);

    // KPI 요약: 조건마다 해당하는 행만 세서, 한 번의 쿼리로 카드 숫자를 만든다
    // branchCode가 null이면 전체 지점, 요청일 기간은 목록과 같은 기준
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
              and so.requestedAt >= :from
              and so.requestedAt < :to
            """)
    SalesOrderKpiResponse summarize(@Param("branchCode") String branchCode,
                                    @Param("from") LocalDateTime from,
                                    @Param("to") LocalDateTime to,
                                    @Param("today") LocalDate today);
}