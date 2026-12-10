package erp.sales.salesorder.dto.request;

import erp.sales.salesorder.SalesOrderStatus;

import java.time.LocalDate;
import java.util.List;

// 발주 요청서 목록 검색 조건 (쿼리 파라미터를 컨트롤러에서 한 덩어리로 묶어 서비스에 넘긴다)
public record SalesOrderSearchCondition(
        // 상태 (여러 개 가능, 비어 있으면 전체)
        List<SalesOrderStatus> statuses,
        // 지점 코드 (본사만 사용, 지점 사용자는 무시하고 자기 지점)
        String branchCode,
        // 요청일 기간 (둘 다 없으면 최근 90일)
        LocalDate from,
        LocalDate to,
        // true면 지연 건만
        boolean delayed,
        // 요청 번호·지점 코드·SKU·부품명 검색어
        String keyword
) {
}