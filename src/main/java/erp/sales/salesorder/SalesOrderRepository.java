package erp.sales.salesorder;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SalesOrderRepository extends JpaRepository<SalesOrder, Long> {

    // 해당 연도 요청 번호 순번 중 가장 큰 값 (예: SO-2026-0007 → 7, 없으면 빈 값)
    // 문자열로 비교하면 "9999"가 "10000"보다 크게 잡히므로 뒤쪽 순번을 숫자로 바꿔 비교한다
    @Query("""
            select max(cast(substring(so.soNumber, :sequenceStart) as Integer))
            from SalesOrder so
            where so.soNumber like :prefix
            """)
    Optional<Integer> findMaxSoSequence(@Param("prefix") String prefix,
                                        @Param("sequenceStart") int sequenceStart);
}