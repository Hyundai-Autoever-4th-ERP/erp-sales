package erp.sales.salesorder;

import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Entity
@Table(name = "sales_order_lines")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SalesOrderLine {

    // 품목 ID
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 소속 요청서 (요청서 없이 품목만 존재할 수 없음)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sales_order_id", nullable = false)
    private SalesOrder salesOrder;

    // 라인 번호 (요청서 안에서 1부터, 요청서 + 라인 번호 조합이 유일)
    @Column(nullable = false)
    private int lineNo;

    // 부품 SKU (Item 서비스의 식별자)
    @Column(nullable = false)
    private String sku;

    // 작성 시점 부품명·단가 (Item 마스터가 바뀌어도 그대로 유지)
    @Column(nullable = false)
    private String nameSnapshot;

    @Column(nullable = false)
    private BigDecimal unitPriceSnapshot;

    // 작성 시점 단위 (Item 마스터 단위, 예: EA·SET)
    private String unitSnapshot;

    // 요청 수량
    @Column(nullable = false)
    private int quantity;

    // 우선순위 (긴급·일반, enum 이름을 문자열로 저장)
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SalesOrderPriority priority;

    // 지점에 실제로 도착한 수량 (도착 확인을 시작할 때 남긴다, 그 전에는 null)
    private Integer receivedQuantity;

    // 생성 메서드만 열어 두고 생성자는 private로 막기
    private SalesOrderLine(SalesOrder salesOrder, int lineNo, String sku, String nameSnapshot, String unitSnapshot,
                           BigDecimal unitPriceSnapshot, int quantity, SalesOrderPriority priority) {
        this.salesOrder = salesOrder;
        this.lineNo = lineNo;
        this.sku = sku;
        this.nameSnapshot = nameSnapshot;
        this.unitSnapshot = unitSnapshot;
        this.unitPriceSnapshot = unitPriceSnapshot;
        this.quantity = quantity;
        this.priority = priority;
    }

    // 요청서 작성 시 SalesOrder에서만 호출한다 (같은 패키지 안에서만 사용)
    static SalesOrderLine create(SalesOrder salesOrder, int lineNo, RequestLine requestLine) {
        validate(requestLine);
        // 우선순위를 고르지 않으면 일반
        SalesOrderPriority priority = requestLine.priority() == null ? SalesOrderPriority.NORMAL : requestLine.priority();
        return new SalesOrderLine(salesOrder, lineNo, requestLine.sku(), requestLine.name(), requestLine.unit(),
                requestLine.unitPrice(), requestLine.quantity(), priority);
    }

    // 초안 수정 시 SalesOrder에서만 호출한다 (같은 라인 번호에 새 품목 내용을 덮어쓴다)
    void overwrite(RequestLine requestLine) {
        validate(requestLine);
        this.sku = requestLine.sku();
        this.nameSnapshot = requestLine.name();
        this.unitSnapshot = requestLine.unit();
        this.unitPriceSnapshot = requestLine.unitPrice();
        this.quantity = requestLine.quantity();
        this.priority = requestLine.priority() == null ? SalesOrderPriority.NORMAL : requestLine.priority();
    }

    // 도착 확인을 시작할 때 SalesOrder에서만 호출한다
    void recordReceived(int receivedQuantity) {
        this.receivedQuantity = receivedQuantity;
    }

    // 지점 입고가 거절돼 도착 확인 시작을 취소할 때 SalesOrder에서만 호출한다
    void clearReceived() {
        this.receivedQuantity = null;
    }

    // 수량은 1 이상, 단가는 0 이상 (DB CHECK 제약과 같은 규칙)
    static void validate(RequestLine requestLine) {
        if (requestLine.quantity() < 1
                || requestLine.unitPrice() == null
                || requestLine.unitPrice().signum() < 0) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
    }

    // 긴급 품목인지
    public boolean isUrgent() {
        return priority == SalesOrderPriority.URGENT;
    }

    // 품목 금액 (단가 × 수량)
    public BigDecimal amount() {
        return unitPriceSnapshot.multiply(BigDecimal.valueOf(quantity));
    }
}