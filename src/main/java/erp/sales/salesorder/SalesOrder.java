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
import java.util.Map;
import java.util.Objects;

@Entity
@Table(name = "sales_orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SalesOrder {

    // 도착 희망일은 요청일부터 최대 60일 이후까지 (화면 SO-05)
    private static final int MAX_DELIVERY_DAYS = 60;

    // 도착 메모 최대 길이 (화면 SO-06)
    private static final int MAX_RECEIVE_MEMO_LENGTH = 500;
    private static final int MAX_TRACKING_NUMBER_LENGTH = 50;
    private static final int MAX_SHIP_MEMO_LENGTH = 500;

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

    // 취소자 사번, 취소 시점 이름, 취소 시각, 취소 사유 (취소 전에는 null)
    private String cancelledBy;

    private String cancelledByName;

    private LocalDateTime cancelledAt;

    private String cancelReason;

    // 취소한 쪽 (지점 취소 BRANCH, 본사 취소 HQ, 취소 전에는 null)
    // 본사 취소는 재고 해제 결과를 기다리는 동안(APPROVED)에도 HQ로 남아 있어 출고를 막는다
    @Enumerated(EnumType.STRING)
    private SalesOrderCancelSide cancelledBySide;

    // 승인자 사번, 승인 시점 이름, 승인 시각 (승인 전에는 null)
    private String approvedBy;

    private String approvedByName;

    private LocalDateTime approvedAt;

    // 재고를 잡은 본사 창고 코드 (승인을 시작할 때 지점의 공급 창고로 정한다, 승인 처리 전에는 null)
    private String fromWarehouseCode;

    // Inventory 재고 예약 ID (예약이 끝나 승인되면 채운다, 승인 전에는 null)
    private Long reservationId;

    // 승인 처리 중에 Inventory 예약 요청을 보내고 결과를 기다리는 시도 수
    @Column(nullable = false)
    private int approvalPending;

    // 승인 처리 중에 결과를 모르고(503) 끝난 시도가 있었는지 (그 요청이 늦게 도착해 재고를 잡을 수 있다)
    @Column(nullable = false)
    private boolean approvalUnknown;

    // 출고자 사번, 출고 시점 이름, 출고 시각 (출고 전에는 null)
    private String shippedBy;

    private String shippedByName;

    private LocalDateTime shippedAt;

    // 출고 입력값: 실제 출고한 날, 송장번호, 출고 메모 (처음 출고를 누를 때 남긴 값, 출고 전에는 null)
    private LocalDate shippedDate;

    private String trackingNumber;

    private String shipMemo;

    // 수령자 사번, 수령 시점 이름, 수령 시각 (지점 도착 확인을 처음 누른 사람·시각, 도착 확인 전에는 null)
    private String receivedBy;

    private String receivedByName;

    private LocalDateTime receivedAt;

    // 도착 차이 사유·메모 (도착 확인을 시작할 때 남긴다, 모든 품목이 출고 수량대로 도착하면 사유는 null)
    @Enumerated(EnumType.STRING)
    private ArrivalDiscrepancyReason receiveDiscrepancyReason;

    private String receiveMemo;

    // 반려자 사번, 반려 시점 이름, 반려 시각, 반려 사유 (반려 전에는 null)
    private String rejectedBy;

    private String rejectedByName;

    private LocalDateTime rejectedAt;

    private String rejectReason;

    // 비관적 락(행 잠금)으로 동시 요청을 제약
    // 낙관적 락(버전)으로 오래된 화면에서 제출(갱신 손실)을 막음
    @Version
    private Long version;

    // 요청 품목 (요청서를 통해서만 추가, 라인 번호 순서로 조회)
    @OneToMany(mappedBy = "salesOrder", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineNo ASC")
    private List<SalesOrderLine> lines = new ArrayList<>();

    // 생성 메서드만 열어 두고 생성자는 private로 막기
    private SalesOrder(String soNumber, String branchCode, String note, String requestedBy, String requestedByName,
                       LocalDateTime requestedAt, LocalDate requestedDeliveryDate, SalesOrderStatus status) {
        this.soNumber = soNumber;
        this.branchCode = branchCode;
        this.note = note;
        this.requestedBy = requestedBy;
        this.requestedByName = requestedByName;
        this.requestedAt = requestedAt;
        this.requestedDeliveryDate = requestedDeliveryDate;
        this.status = status;
    }

    // 요청서 작성: 작성하면 바로 본사에 제출된 상태(REQUESTED), 품목은 적은 순서대로 라인 번호 1, 2, 3...
    public static SalesOrder request(String soNumber, String branchCode, String note,
                                     String requestedBy, String requestedByName, LocalDateTime requestedAt,
                                     LocalDate requestedDeliveryDate, List<RequestLine> requestLines) {
        return create(SalesOrderStatus.REQUESTED, soNumber, branchCode, note, requestedBy, requestedByName,
                requestedAt, requestedDeliveryDate, requestLines);
    }

    // 임시저장: 작성 중(DRAFT)으로 저장하고, 요청 시각은 저장 시각으로 두었다가 제출할 때 바꾼다
    public static SalesOrder draft(String soNumber, String branchCode, String note,
                                   String requestedBy, String requestedByName, LocalDateTime savedAt,
                                   LocalDate requestedDeliveryDate, List<RequestLine> requestLines) {
        return create(SalesOrderStatus.DRAFT, soNumber, branchCode, note, requestedBy, requestedByName,
                savedAt, requestedDeliveryDate, requestLines);
    }

    // 작성·임시저장 공통: 도착 희망일·품목을 검사하고 품목에 라인 번호를 매긴다
    private static SalesOrder create(SalesOrderStatus status, String soNumber, String branchCode, String note,
                                     String requestedBy, String requestedByName, LocalDateTime requestedAt,
                                     LocalDate requestedDeliveryDate, List<RequestLine> requestLines) {
        validateDeliveryDate(requestedAt, requestedDeliveryDate);
        validateLines(requestLines);

        SalesOrder salesOrder = new SalesOrder(soNumber, branchCode, note, requestedBy, requestedByName,
                requestedAt, requestedDeliveryDate, status);
        salesOrder.replaceLines(requestLines);
        return salesOrder;
    }

    // 초안 수정: 작성 중(DRAFT)인 요청서만 고칠 수 있다
    // 비고는 받은 값으로 바꾸고, 도착 희망일·품목은 보냈을 때(null이 아닐 때)만 바꾼다
    public void revise(LocalDate requestedDeliveryDate, String note, List<RequestLine> requestLines,
                       LocalDateTime now) {
        requireStatus(SalesOrderStatus.DRAFT);
        // 도착 희망일은 보냈을 때만 검사하고 바꾼다 (저장된 희망일이 지났는지는 제출할 때 검사)
        if (requestedDeliveryDate != null) {
            validateDeliveryDate(now, requestedDeliveryDate);
        }
        if (requestLines != null) {
            validateLines(requestLines);
            replaceLines(requestLines);
        }
        if (requestedDeliveryDate != null) {
            this.requestedDeliveryDate = requestedDeliveryDate;
        }
        this.note = note;
    }

    // 제출: 작성 중(DRAFT) → 승인 대기(REQUESTED), 요청 시각을 제출 시각으로 바꾼다
    // 임시저장해 둔 사이 도착 희망일이 지났으면 제출할 수 없다
    public void submit(LocalDateTime submittedAt) {
        requireStatus(SalesOrderStatus.DRAFT);
        validateDeliveryDate(submittedAt, requestedDeliveryDate);
        this.status = SalesOrderStatus.REQUESTED;
        this.requestedAt = submittedAt;
    }

    // 취소: 승인 전(DRAFT, REQUESTED)인 요청서만 취소할 수 있고, 취소 사유는 반드시 남긴다
    // 승인 처리 중(APPROVING)이면 재고가 이미 잡혔을 수 있어서 취소할 수 없다
    public void cancel(String cancelledBy, String cancelledByName, LocalDateTime cancelledAt, String cancelReason) {
        if (cancelReason == null || cancelReason.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        if (status == SalesOrderStatus.APPROVING) {
            throw new BusinessException(ErrorCode.SALES_ORDER_APPROVING);
        }
        if (status != SalesOrderStatus.DRAFT && status != SalesOrderStatus.REQUESTED) {
            throw new BusinessException(ErrorCode.SALES_ORDER_INVALID_STATUS);
        }
        this.status = SalesOrderStatus.CANCELLED;
        this.cancelledBy = cancelledBy;
        this.cancelledByName = cancelledByName;
        this.cancelledAt = cancelledAt;
        this.cancelReason = cancelReason;
        this.cancelledBySide = SalesOrderCancelSide.BRANCH;
    }

    // 승인 시작: 승인 대기(REQUESTED) → 승인 처리 중(APPROVING), 재고를 잡을 본사 창고를 정하고 시도 기록을 새로 시작한다
    // 이미 승인 처리 중이면 처음 정한 창고 그대로 둔다 (예약 결과를 몰라 남은 요청서를 다시 승인할 때)
    // 어느 쪽이든 결과를 기다리는 시도를 하나 늘린다
    public void startApproving(String fromWarehouseCode) {
        if (status == SalesOrderStatus.REQUESTED) {
            this.status = SalesOrderStatus.APPROVING;
            this.fromWarehouseCode = fromWarehouseCode;
            this.approvalPending = 0;
            this.approvalUnknown = false;
        } else {
            requireStatus(SalesOrderStatus.APPROVING);
        }
        this.approvalPending++;
    }

    // 승인 시도가 거절(재고 부족·창고 사용 중지·해제된 예약)로 끝남
    // 결과를 기다리는 시도가 더 없고 결과를 모르고 끝난 시도도 없었으면 승인 대기(REQUESTED)로 되돌린다
    // 해제된 예약은 같은 요청 번호로 더 이상 재고를 잡을 수 없으므로 다른 시도와 상관없이 바로 되돌린다
    // 승인 처리 중이 아니면(다른 시도가 먼저 끝냄) 아무것도 바꾸지 않는다
    public void finishApprovalRejected(boolean reservationReleased) {
        if (status != SalesOrderStatus.APPROVING) {
            return;
        }
        this.approvalPending = Math.max(0, approvalPending - 1);
        if (!reservationReleased && (approvalPending > 0 || approvalUnknown)) {
            return;
        }
        this.status = SalesOrderStatus.REQUESTED;
        this.fromWarehouseCode = null;
        this.approvalPending = 0;
        this.approvalUnknown = false;
    }

    // 승인 시도가 결과를 모르고(503) 끝남: 그 요청이 늦게 도착해 재고를 잡을 수 있으므로 기억해 둔다
    // 승인 처리 중이 아니면(다른 시도가 먼저 끝냄) 아무것도 바꾸지 않는다
    public void finishApprovalUnknown() {
        if (status != SalesOrderStatus.APPROVING) {
            return;
        }
        this.approvalPending = Math.max(0, approvalPending - 1);
        this.approvalUnknown = true;
    }

    // 승인: 승인 처리 중(APPROVING) → 승인(APPROVED), Inventory 재고 예약 ID를 남긴다
    // 재고는 승인할 때 예약으로 잡아 두고, 출고할 때 예약을 확정해 실제로 뺀다
    public void approve(Long reservationId, String approvedBy, String approvedByName, LocalDateTime approvedAt) {
        requireStatus(SalesOrderStatus.APPROVING);
        this.status = SalesOrderStatus.APPROVED;
        this.reservationId = reservationId;
        this.approvalPending = 0;
        this.approvalUnknown = false;
        this.approvedBy = approvedBy;
        this.approvedByName = approvedByName;
        this.approvedAt = approvedAt;
    }

    // 반려: 승인 대기(REQUESTED) → 반려(REJECTED), 반려 사유는 반드시 남긴다
    public void reject(String rejectedBy, String rejectedByName, LocalDateTime rejectedAt, String rejectReason) {
        if (rejectReason == null || rejectReason.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        if (status == SalesOrderStatus.APPROVING) {
            throw new BusinessException(ErrorCode.SALES_ORDER_APPROVING);
        }
        requireStatus(SalesOrderStatus.REQUESTED);
        this.status = SalesOrderStatus.REJECTED;
        this.rejectedBy = rejectedBy;
        this.rejectedByName = rejectedByName;
        this.rejectedAt = rejectedAt;
        this.rejectReason = rejectReason;
    }

    // 출고 시작: 승인(APPROVED) 상태에서 처음 출고를 누른 사람·시각을 남긴다
    // 이미 출고를 시작했으면 처음 사람·시각을 그대로 둔다 (재고 확정 결과를 몰라 다른 직원이 다시 출고할 때)
    public void startShipping(String shippedBy, String shippedByName, LocalDateTime shippedAt, ShippingInfo shipping) {
        requireStatus(SalesOrderStatus.APPROVED);
        // 본사 취소를 시작한 요청서는 재고 예약이 풀렸을 수 있어서 출고할 수 없다
        if (isHqCancelStarted()) {
            throw new BusinessException(ErrorCode.SALES_ORDER_INVALID_STATUS);
        }
        validateShipping(shipping, shippedAt.toLocalDate());
        if (this.shippedBy != null) {
            return;
        }
        this.shippedBy = shippedBy;
        this.shippedByName = shippedByName;
        this.shippedAt = shippedAt;
        this.shippedDate = shipping.shippedDate();
        this.trackingNumber = trimToNull(shipping.trackingNumber());
        this.shipMemo = trimToNull(shipping.memo());
    }

    // 출고 입력값 검사: 출고 일자는 필수이고 승인일부터 오늘(한국 시간)까지, 송장번호 50자·메모 500자 이하 (어기면 400)
    // 승인 시각이 없는 예전 요청서는 승인일을 검사하지 않는다
    // 다시 출고할 때도 검사한다 (값은 처음 출고할 때 남긴 것을 그대로 둔다)
    private void validateShipping(ShippingInfo shipping, LocalDate today) {
        if (shipping == null || shipping.shippedDate() == null || shipping.shippedDate().isAfter(today)) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        if (approvedAt != null && shipping.shippedDate().isBefore(approvedAt.toLocalDate())) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        String trackingNumber = trimToNull(shipping.trackingNumber());
        if (trackingNumber != null && trackingNumber.length() > MAX_TRACKING_NUMBER_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        String memo = trimToNull(shipping.memo());
        if (memo != null && memo.length() > MAX_SHIP_MEMO_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
    }

    // 이미 출고를 시작했는지 (처음 출고자가 남아 있는지)
    public boolean isShippingStarted() {
        return shippedBy != null;
    }

    // 출고: 승인(APPROVED) → 출고(SHIPPED, 배송 중). 출고자·출고 시각은 출고를 시작할 때 남긴 값
    public void ship() {
        requireStatus(SalesOrderStatus.APPROVED);
        if (!isShippingStarted()) {
            throw new BusinessException(ErrorCode.SALES_ORDER_INVALID_STATUS);
        }
        this.status = SalesOrderStatus.SHIPPED;
    }

    // 본사 취소 시작: 승인(APPROVED) 상태에서 처음 본사 취소를 누른 사람·시각·사유를 남긴다
    // 이미 시작했으면 처음 사람·시각·사유를 그대로 둔다 (재고 해제 결과를 몰라 다른 직원이 다시 취소할 때)
    // 출고를 시작한 요청서는 재고가 이미 빠졌을 수 있어서 취소할 수 없다
    public void startHqCancel(String cancelledBy, String cancelledByName, LocalDateTime cancelledAt, String cancelReason) {
        if (cancelReason == null || cancelReason.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        requireStatus(SalesOrderStatus.APPROVED);
        if (isShippingStarted()) {
            throw new BusinessException(ErrorCode.SALES_ORDER_INVALID_STATUS);
        }
        if (isHqCancelStarted()) {
            return;
        }
        this.cancelledBy = cancelledBy;
        this.cancelledByName = cancelledByName;
        this.cancelledAt = cancelledAt;
        this.cancelReason = cancelReason;
        this.cancelledBySide = SalesOrderCancelSide.HQ;
    }

    // 본사 취소 시작 기록 지우기: Inventory가 예약 해제를 거절하면(예약 없음·이미 출고에 쓰임) 풀린 재고가 없으므로
    // 시작 기록을 지워 다시 출고하거나 취소할 수 있게 되돌린다
    public void abortHqCancel() {
        requireStatus(SalesOrderStatus.APPROVED);
        this.cancelledBy = null;
        this.cancelledByName = null;
        this.cancelledAt = null;
        this.cancelReason = null;
        this.cancelledBySide = null;
    }

    // 이미 본사 취소를 시작했는지 (처음 본사 취소자가 남아 있는지)
    public boolean isHqCancelStarted() {
        return cancelledBySide == SalesOrderCancelSide.HQ;
    }

    // 본사 취소: 승인(APPROVED) → 취소(CANCELLED). 취소자·시각·사유는 본사 취소를 시작할 때 남긴 값
    public void hqCancel() {
        requireStatus(SalesOrderStatus.APPROVED);
        if (!isHqCancelStarted()) {
            throw new BusinessException(ErrorCode.SALES_ORDER_INVALID_STATUS);
        }
        this.status = SalesOrderStatus.CANCELLED;
    }

    // 도착 확인 시작: 출고(SHIPPED) 상태에서 처음 도착 확인을 누른 사람·시각을 남긴다
    // 이미 시작했으면 처음 사람·시각을 그대로 둔다 (지점 재고 반영 결과를 몰라 다른 직원이 다시 확인할 때)
    // 품목별 도착 수량·차이 사유·메모도 처음 확인할 때 남기고, 다시 확인할 때 내용이 처음과 다르면 409
    public void startReceiving(String receivedBy, String receivedByName, LocalDateTime receivedAt,
                               ArrivalCheck arrival) {
        requireStatus(SalesOrderStatus.SHIPPED);
        validateArrival(arrival);
        String memo = normalizeMemo(arrival.memo());
        if (isReceivingStarted()) {
            if (!isSameArrival(arrival, memo)) {
                throw new BusinessException(ErrorCode.SALES_ORDER_ARRIVAL_MISMATCH);
            }
            return;
        }
        recordArrival(receivedBy, receivedByName, receivedAt, arrival);
    }

    // 도착 확인 시작 취소: 지점 입고가 거절되면(이 내용으로는 지점 재고에 반영되지 않음) 시작 기록을 지운다
    // 처음 수령자·도착 수량·차이 사유·메모가 비워지므로 도착 수량을 다시 입력해 도착 확인할 수 있다
    public void cancelReceiving() {
        requireStatus(SalesOrderStatus.SHIPPED);
        this.receivedBy = null;
        this.receivedByName = null;
        this.receivedAt = null;
        this.receiveDiscrepancyReason = null;
        this.receiveMemo = null;
        lines.forEach(SalesOrderLine::clearReceived);
    }

    // 지점 재고에 반영된 시도의 수령자·수령 시각·검수 내용으로 시작 기록을 맞춘다
    // 보통은 시작 기록과 같고, 그 시도의 응답을 기다리는 사이 다른 시도의 거절로 시작 기록이 지워졌거나
    // 다른 내용으로 다시 시작됐으면 지점 재고에 반영된 이 값으로 다시 남긴다
    public void recordAcceptedArrival(String receivedBy, String receivedByName, LocalDateTime receivedAt,
                                      ArrivalCheck arrival) {
        requireStatus(SalesOrderStatus.SHIPPED);
        validateArrival(arrival);
        recordArrival(receivedBy, receivedByName, receivedAt, arrival);
    }

    // 이미 도착 확인을 시작했는지 (처음 수령자가 남아 있는지)
    public boolean isReceivingStarted() {
        return receivedBy != null;
    }

    // 도착 확인: 출고(SHIPPED) → 도착(RECEIVED). 수령자·수령 시각은 도착 확인을 시작할 때 남긴 값
    public void receive() {
        requireStatus(SalesOrderStatus.SHIPPED);
        if (!isReceivingStarted()) {
            throw new BusinessException(ErrorCode.SALES_ORDER_INVALID_STATUS);
        }
        this.status = SalesOrderStatus.RECEIVED;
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

    // 품목에서 긴급도·총 수량·총 금액을 계산해 헤더에 저장 (작성·초안 수정 때 품목을 바꾼 뒤 다시 계산한다)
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

    // 수령자·수령 시각·검수 내용을 남긴다 (검사는 부르는 쪽에서 먼저 한다)
    private void recordArrival(String receivedBy, String receivedByName, LocalDateTime receivedAt,
                               ArrivalCheck arrival) {
        this.receivedBy = receivedBy;
        this.receivedByName = receivedByName;
        this.receivedAt = receivedAt;
        this.receiveDiscrepancyReason = arrival.discrepancyReason();
        this.receiveMemo = normalizeMemo(arrival.memo());
        lines.forEach(line -> line.recordReceived(arrival.receivedQuantities().get(line.getSku())));
    }

    // 도착 검수 내용 검사 (화면 SO-06, 하나라도 어기면 400)
    // 요청서의 모든 품목에 도착 수량이 하나씩 있어야 하고, 도착 수량은 0 이상 출고 수량(= 요청 수량) 이하
    // 출고 수량과 다른 품목이 있으면 차이 사유가 필수이고, 모두 같으면 차이 사유를 받지 않는다
    // 차이 사유가 기타면 메모가 필수
    private void validateArrival(ArrivalCheck arrival) {
        Map<String, Integer> receivedQuantities = arrival.receivedQuantities();
        if (receivedQuantities == null || receivedQuantities.size() != lines.size()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        boolean hasDiscrepancy = false;
        for (SalesOrderLine line : lines) {
            Integer received = receivedQuantities.get(line.getSku());
            if (received == null || received < 0 || received > line.getQuantity()) {
                throw new BusinessException(ErrorCode.INVALID_REQUEST);
            }
            if (received != line.getQuantity()) {
                hasDiscrepancy = true;
            }
        }
        if (hasDiscrepancy != (arrival.discrepancyReason() != null)) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        String memo = normalizeMemo(arrival.memo());
        if (arrival.discrepancyReason() == ArrivalDiscrepancyReason.OTHER && memo == null) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        if (memo != null && memo.length() > MAX_RECEIVE_MEMO_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
    }

    // 처음 도착 확인한 내용과 같은지 (품목별 도착 수량, 차이 사유, 메모)
    private boolean isSameArrival(ArrivalCheck arrival, String memo) {
        return receiveDiscrepancyReason == arrival.discrepancyReason()
                && Objects.equals(receiveMemo, memo)
                && lines.stream().allMatch(line ->
                Objects.equals(line.getReceivedQuantity(), arrival.receivedQuantities().get(line.getSku())));
    }

    // 빈 메모는 없는 것으로 본다
    private static String normalizeMemo(String memo) {
        return memo == null || memo.isBlank() ? null : memo;
    }

    // 출고 입력값의 앞뒤 공백을 지우고, 비어 있으면 null
    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    // 지금 상태가 아니면 409
    private void requireStatus(SalesOrderStatus expected) {
        if (status != expected) {
            throw new BusinessException(ErrorCode.SALES_ORDER_INVALID_STATUS);
        }
    }

    // 품목을 통째로 바꾸고 라인 번호를 1부터 다시 매긴 뒤, 긴급도·총 수량·총 금액을 다시 계산한다
    // 같은 라인 번호는 기존 라인을 재사용해 내용만 덮어쓴다
    // (지우고 같은 번호로 새로 넣으면 Hibernate가 INSERT를 DELETE보다 먼저 실행해 (sales_order_id, line_no) UNIQUE에 걸린다)
    private void replaceLines(List<RequestLine> requestLines) {
        // 먼저 모든 품목을 검사한다 (하나라도 잘못되면 기존 품목은 그대로 남는다)
        requestLines.forEach(SalesOrderLine::validate);

        for (int i = 0; i < requestLines.size(); i++) {
            if (i < lines.size()) {
                lines.get(i).overwrite(requestLines.get(i));
            } else {
                lines.add(SalesOrderLine.create(this, i + 1, requestLines.get(i)));
            }
        }
        // 남는 기존 라인은 뒤에서부터 지운다 (orphanRemoval로 DELETE)
        while (lines.size() > requestLines.size()) {
            lines.remove(lines.size() - 1);
        }
        summarizeLines();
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