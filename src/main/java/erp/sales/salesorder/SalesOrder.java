package erp.sales.salesorder;

import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Entity
@Table(name = "sales_orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SalesOrder {

    // 도착 희망일은 요청일부터 최대 60일 이후까지 (화면 SO-05)
    private static final int MAX_DELIVERY_DAYS = 60;

    // 요청서 ID
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 요청 번호 (예: SO-2026-0001)
    @Column(nullable = false, unique = true)
    private String soNumber;

    // 요청 지점 코드 (지점 창고 코드, 예: WH-BR-001)
    @Column(nullable = false)
    private String branchCode;

    // 상태 (enum 이름을 문자열로 저장)
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SalesOrderStatus status;

    // 요청자 사번, 요청 시점 이름, 요청 시각
    @Column(nullable = false)
    private String requestedBy;

    private String requestedByName;

    @Column(nullable = false)
    private LocalDateTime requestedAt;

    // 도착 희망일 (지점이 고른 날짜, 지연 판정 기준)
    @Column(nullable = false)
    private LocalDate requestedDeliveryDate;

    // 긴급도 (품목 중 하나라도 긴급이면 URGENT, 목록 필터용)
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SalesOrderPriority priority;

    // 총 요청 수량 (품목 단위가 모두 같을 때만, 섞이면 null)
    private Long totalQuantity;

    // 총 금액 (품목별 단가 × 수량 합계, 목록 정렬용)
    @Column(nullable = false)
    private BigDecimal totalAmount;

    // 비고
    private String note;

    // 버전 (낙관적 락): 승인·거절·출고가 동시에 들어와도 하나만 성공한다
    @Version
    private Long version;

    // 요청 품목 (요청서를 통해서만 추가, 라인 번호 순서로 조회)
    @OneToMany(mappedBy = "salesOrder", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineNo ASC")
    private List<SalesOrderLine> lines = new ArrayList<>();

    // 생성 메서드만 열어 두고 생성자는 private로 막기
    private SalesOrder(String soNumber, String branchCode, String note, String requestedBy, String requestedByName,
                       LocalDateTime requestedAt, LocalDate requestedDeliveryDate) {
        this.soNumber = soNumber;
        this.branchCode = branchCode;
        this.note = note;
        this.requestedBy = requestedBy;
        this.requestedByName = requestedByName;
        this.requestedAt = requestedAt;
        this.requestedDeliveryDate = requestedDeliveryDate;
        this.status = SalesOrderStatus.REQUESTED;
    }

    // 요청서 작성: 작성하면 바로 본사에 제출된 상태(REQUESTED), 품목은 적은 순서대로 라인 번호 1, 2, 3...
    public static SalesOrder request(String soNumber, String branchCode, String note,
                                     String requestedBy, String requestedByName, LocalDateTime requestedAt,
                                     LocalDate requestedDeliveryDate, List<RequestLine> requestLines) {
        validateDeliveryDate(requestedAt, requestedDeliveryDate);
        validateLines(requestLines);

        SalesOrder salesOrder = new SalesOrder(soNumber, branchCode, note, requestedBy, requestedByName,
                requestedAt, requestedDeliveryDate);
        for (int i = 0; i < requestLines.size(); i++) {
            salesOrder.lines.add(SalesOrderLine.create(salesOrder, i + 1, requestLines.get(i)));
        }
        salesOrder.summarizeLines();
        return salesOrder;
    }

    // 품목은 밖에서 바꿀 수 없게 읽기 전용으로 내준다
    public List<SalesOrderLine> getLines() {
        return Collections.unmodifiableList(lines);
    }

    // 긴급 요청서인지
    public boolean isUrgent() {
        return priority == SalesOrderPriority.URGENT;
    }

    // 도착 희망일: 요청일 당일부터 60일 이후까지 (과거·60일 초과는 400)
    // 서비스가 부품 조회 전에 먼저 부를 수 있게 같은 패키지에 열어 둔다
    static void validateDeliveryDate(LocalDateTime requestedAt, LocalDate requestedDeliveryDate) {
        LocalDate today = requestedAt.toLocalDate();
        if (requestedDeliveryDate == null
                || requestedDeliveryDate.isBefore(today)
                || requestedDeliveryDate.isAfter(today.plusDays(MAX_DELIVERY_DAYS))) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
    }

    // 품목에서 긴급도·총 수량·총 금액을 계산해 헤더에 저장 (품목은 작성 후 바뀌지 않는다)
    // 총 수량은 int 범위를 넘을 수 있어 long으로 더한다
    private void summarizeLines() {
        this.priority = lines.stream().anyMatch(SalesOrderLine::isUrgent)
                ? SalesOrderPriority.URGENT : SalesOrderPriority.NORMAL;
        this.totalQuantity = hasSingleUnit()
                ? lines.stream().mapToLong(SalesOrderLine::getQuantity).sum() : null;
        this.totalAmount = lines.stream().map(SalesOrderLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    // 모든 품목의 단위가 같은지 (단위가 없는 품목이 있으면 같다고 보지 않는다)
    private boolean hasSingleUnit() {
        return lines.stream().allMatch(line -> line.getUnitSnapshot() != null)
                && lines.stream().map(SalesOrderLine::getUnitSnapshot).distinct().count() == 1;
    }

    // 품목 규칙
    private static void validateLines(List<RequestLine> requestLines) {
        // 품목이 하나도 없는 요청서는 만들 수 없다
        if (requestLines == null || requestLines.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        // 같은 부품은 한 줄로만 적는다 (수량을 합쳐서)
        long distinctSkus = requestLines.stream().map(RequestLine::sku).distinct().count();
        if (distinctSkus != requestLines.size()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
    }
}