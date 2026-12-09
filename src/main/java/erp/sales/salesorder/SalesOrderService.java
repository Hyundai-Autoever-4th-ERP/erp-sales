package erp.sales.salesorder;

import erp.sales.client.item.ItemClient;
import erp.sales.client.item.ItemInfo;
import erp.sales.common.auth.AuthUser;
import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import erp.sales.salesorder.dto.request.SalesOrderCreateRequest;
import erp.sales.salesorder.dto.request.SalesOrderLineRequest;
import erp.sales.salesorder.dto.response.SalesOrderDetailResponse;
import erp.sales.salesorder.dto.response.SalesOrderKpiResponse;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class SalesOrderService {

    // 업무 기준 시간대
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");

    // 요청 번호 형식 (SO-연도-순번, 순번은 최소 4자리로 앞을 0으로 채움. 예: SO-2026-0001, SO-2026-10000)
    private static final String SO_NUMBER_FORMAT = "SO-%d-%04d";

    // 요청 번호 UNIQUE 제약 이름(schema.sql)과 PostgreSQL의 UNIQUE 위반 코드
    private static final String SO_NUMBER_UNIQUE = "sales_orders_so_number_key";
    private static final String UNIQUE_VIOLATION = "23505";

    // 생성자 주입
    private final SalesOrderRepository salesOrderRepository;
    private final ItemClient itemClient;
    // 현재 시각 (테스트에서 날짜를 고정할 수 있게 주입받는다)
    private final Clock clock;

    // 요청서 작성: 바로 REQUESTED로 저장하고, 품목의 부품명·단가는 지금 Item 값을 복사한다
    // 요청 지점·요청자는 컨트롤러가 로그인 토큰에서 꺼내 넘겨준다
    @Transactional
    public SalesOrderDetailResponse createSalesOrder(SalesOrderCreateRequest request, String branchCode,
                                                     String requestedBy, String requestedByName) {
        // 같은 SKU가 두 줄이면 400 (부품 조회 전에)
        validateUniqueSkus(request.lines());

        // 도착 희망일이 오늘 ~ 60일 이후가 아니면 400 (부품 조회 전에)
        LocalDateTime now = LocalDateTime.now(clock.withZone(BUSINESS_ZONE));
        SalesOrder.validateDeliveryDate(now, request.requestedDeliveryDate());

        // 부품: 지금 이름·단가를 가져와 스냅샷으로 쓴다 (없으면 404, 거래 중단이면 409)
        List<RequestLine> requestLines = toRequestLines(request.lines());

        SalesOrder salesOrder = SalesOrder.request(nextSoNumber(now.getYear()), branchCode, request.note(),
                requestedBy, requestedByName, now, request.requestedDeliveryDate(), requestLines);

        try {
            // 바로 INSERT를 실행해서 요청 번호 UNIQUE 위반을 이 자리에서 잡는다
            salesOrderRepository.saveAndFlush(salesOrder);
        } catch (DataIntegrityViolationException e) {
            // 동시에 작성되어 같은 번호를 받은 경우 → DB UNIQUE 제약이 막음 → 409 (다시 요청하면 다음 번호를 받는다)
            if (isSoNumberConflict(e)) {
                throw new BusinessException(ErrorCode.SALES_ORDER_NUMBER_CONFLICT);
            }
            throw e;
        }
        return SalesOrderDetailResponse.from(salesOrder);
    }

    // 상세 조회 (SO-02). 지점 사용자가 다른 지점 요청서를 보면 없는 것과 같게 404
    public SalesOrderDetailResponse getSalesOrder(String soNumber, AuthUser user) {
        String scope = branchScope(user);
        SalesOrder salesOrder = salesOrderRepository.findDetailBySoNumber(soNumber)
                .filter(order -> scope == null || scope.equals(order.getBranchCode()))
                .orElseThrow(() -> new BusinessException(ErrorCode.SALES_ORDER_NOT_FOUND));
        return SalesOrderDetailResponse.from(salesOrder);
    }

    // KPI 요약 (SO-01·SO-04 상단 카드). 지점 사용자는 자기 지점만, 본사·관리자는 전체
    public SalesOrderKpiResponse getKpi(AuthUser user) {
        return salesOrderRepository.summarize(branchScope(user), today());
    }

    // 조회 범위: 지점 사용자는 자기 지점 코드, 본사·관리자는 null(전체)
    // 지점 사용자인데 지점 코드가 없으면 null(전체)이 되지 않게 403
    private String branchScope(AuthUser user) {
        if (!user.role().isBranch()) {
            return null;
        }
        if (user.tenancyCode() == null || user.tenancyCode().isBlank()) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return user.tenancyCode();
    }

    // 업무 기준 오늘 (지연 판정 기준)
    private LocalDate today() {
        return LocalDate.now(clock.withZone(BUSINESS_ZONE));
    }

    // 같은 SKU가 두 줄이면 400 (부품을 조회하기 전에 확인해야 없는·거래 중단 SKU를 두 줄 보내도 404·409가 아니라 400이 된다)
    private void validateUniqueSkus(List<SalesOrderLineRequest> lines) {
        long distinctSkus = lines.stream().map(SalesOrderLineRequest::sku).distinct().count();
        if (distinctSkus != lines.size()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
    }

    // 요청 품목 + Item 부품 정보 → 도메인이 쓰는 작성 재료
    private List<RequestLine> toRequestLines(List<SalesOrderLineRequest> lines) {
        Map<String, ItemInfo> items = itemClient.findBySkus(
                lines.stream().map(SalesOrderLineRequest::sku).toList());

        List<RequestLine> requestLines = new ArrayList<>();
        for (SalesOrderLineRequest line : lines) {
            requestLines.add(toRequestLine(items.get(line.sku()), line));
        }
        return requestLines;
    }

    // Item 부품 하나 → 작성 재료 (없으면 404, 거래 중단이면 409)
    private RequestLine toRequestLine(ItemInfo item, SalesOrderLineRequest line) {
        if (item == null) {
            throw new BusinessException(ErrorCode.ITEM_NOT_FOUND);
        }
        if (!item.active()) {
            throw new BusinessException(ErrorCode.ITEM_INACTIVE);
        }
        return new RequestLine(item.sku(), item.name(), item.unit(), item.unitPrice(), line.quantity(), line.priority());
    }

    // 다음 요청 번호 (해당 연도 가장 큰 순번 + 1)
    private String nextSoNumber(int year) {
        String prefix = "SO-" + year + "-";
        int next = salesOrderRepository.findMaxSoSequence(prefix + "%", prefix.length() + 1)
                .orElse(0) + 1;
        return String.format(SO_NUMBER_FORMAT, year, next);
    }

    // 요청 번호 UNIQUE 위반일 때만 true. 다른 무결성 오류는 다시 시도해도 성공할 수 없으므로 그대로 던진다 (→ 500)
    private boolean isSoNumberConflict(DataIntegrityViolationException e) {
        return e.getCause() instanceof ConstraintViolationException violation
                && UNIQUE_VIOLATION.equals(violation.getSQLState())
                && SO_NUMBER_UNIQUE.equals(violation.getConstraintName());
    }
}