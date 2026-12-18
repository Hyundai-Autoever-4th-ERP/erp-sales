package erp.sales.salesorder;

import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SalesOrderTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 9, 10, 0);
    private static final LocalDate TODAY = NOW.toLocalDate();

    @Test
    @DisplayName("요청서를 작성하면 REQUESTED 상태이고 품목은 적은 순서대로 라인 번호를 받는다")
    void request() {
        SalesOrder salesOrder = request(TODAY.plusDays(7), List.of(
                line("OIL-FLT-001", "오일필터", "EA", "3200", 10, SalesOrderPriority.URGENT),
                line("BRK-PAD-FR-001", "브레이크 패드 (전륜)", "SET", "38500", 5, null)));

        assertThat(salesOrder.getSoNumber()).isEqualTo("SO-2026-0001");
        assertThat(salesOrder.getBranchCode()).isEqualTo("WH-BR-001");
        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
        assertThat(salesOrder.getRequestedBy()).isEqualTo("BR001");
        assertThat(salesOrder.getRequestedAt()).isEqualTo(NOW);
        assertThat(salesOrder.getRequestedDeliveryDate()).isEqualTo(TODAY.plusDays(7));
        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getLineNo).containsExactly(1, 2);
        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getSku).containsExactly("OIL-FLT-001", "BRK-PAD-FR-001");
        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getUnitSnapshot).containsExactly("EA", "SET");
        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getPriority)
                .containsExactly(SalesOrderPriority.URGENT, SalesOrderPriority.NORMAL);
        assertThat(salesOrder.getLines().get(0).getNameSnapshot()).isEqualTo("오일필터");
        assertThat(salesOrder.getLines().get(0).getUnitPriceSnapshot()).isEqualByComparingTo("3200");
        assertThat(salesOrder.getLines().get(0).getQuantity()).isEqualTo(10);
        assertThat(salesOrder.isUrgent()).isTrue();
        assertThat(salesOrder.getPriority()).isEqualTo(SalesOrderPriority.URGENT);
        assertThat(salesOrder.getTotalQuantity()).isNull();
        assertThat(salesOrder.getTotalAmount()).isEqualByComparingTo("224500");
    }

    @Test
    @DisplayName("긴급 품목이 없으면 긴급 요청서가 아니다")
    void request_notUrgent() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        assertThat(salesOrder.isUrgent()).isFalse();
        assertThat(salesOrder.getLines().get(0).getPriority()).isEqualTo(SalesOrderPriority.NORMAL);
        assertThat(salesOrder.getPriority()).isEqualTo(SalesOrderPriority.NORMAL);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 60})
    @DisplayName("도착 희망일은 요청일 당일부터 60일 이후까지 고를 수 있다")
    void request_deliveryDateInRange(int days) {
        SalesOrder salesOrder = request(TODAY.plusDays(days), List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        assertThat(salesOrder.getRequestedDeliveryDate()).isEqualTo(TODAY.plusDays(days));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 61})
    @DisplayName("도착 희망일이 과거이거나 60일을 넘으면 INVALID_REQUEST")
    void request_deliveryDateOutOfRange(int days) {
        assertThatThrownBy(() -> request(TODAY.plusDays(days), List.of(line("OIL-FLT-001", "오일필터", "3200", 1))))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_REQUEST);
    }

    @Test
    @DisplayName("도착 희망일이 없으면 INVALID_REQUEST")
    void request_noDeliveryDate() {
        assertThatThrownBy(() -> request(null, List.of(line("OIL-FLT-001", "오일필터", "3200", 1))))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_REQUEST);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @DisplayName("품목이 없으면 INVALID_REQUEST")
    void request_noLines(List<RequestLine> lines) {
        assertError(lines, ErrorCode.INVALID_REQUEST);
    }

    @Test
    @DisplayName("같은 SKU가 두 줄이면 INVALID_REQUEST")
    void request_duplicateSku() {
        assertError(List.of(
                line("OIL-FLT-001", "오일필터", "3200", 1),
                line("OIL-FLT-001", "오일필터", "3200", 2)), ErrorCode.INVALID_REQUEST);
    }

    @Test
    @DisplayName("수량이 1보다 작으면 INVALID_REQUEST")
    void request_zeroQuantity() {
        assertError(List.of(line("OIL-FLT-001", "오일필터", "3200", 0)), ErrorCode.INVALID_REQUEST);
    }

    @Test
    @DisplayName("단가가 음수이면 INVALID_REQUEST")
    void request_negativePrice() {
        assertError(List.of(line("OIL-FLT-001", "오일필터", "-1", 1)), ErrorCode.INVALID_REQUEST);
    }

    @Test
    @DisplayName("품목 단위가 모두 같으면 총 수량은 수량 합계다")
    void totalQuantity_sameUnit() {
        SalesOrder salesOrder = request(List.of(
                line("OIL-FLT-001", "오일필터", "EA", "3200", 3, null),
                line("AIR-FLT-002", "에어필터", "EA", "4500", 4, null)));

        assertThat(salesOrder.getTotalQuantity()).isEqualTo(7L);
    }

    @Test
    @DisplayName("총 수량·총 금액은 int 범위를 넘어도 음수가 되지 않는다")
    void totals_overIntRange() {
        SalesOrder salesOrder = request(List.of(
                line("OIL-FLT-001", "오일필터", "EA", "1", Integer.MAX_VALUE, null),
                line("AIR-FLT-002", "에어필터", "EA", "1", Integer.MAX_VALUE, null)));

        assertThat(salesOrder.getTotalQuantity()).isEqualTo(2L * Integer.MAX_VALUE);
        assertThat(salesOrder.getTotalAmount()).isEqualByComparingTo(String.valueOf(2L * Integer.MAX_VALUE));
    }

    @Test
    @DisplayName("단위가 없는 품목이 있으면 총 수량은 비어 있다")
    void totalQuantity_unknownUnit() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", null, "3200", 1, null)));

        assertThat(salesOrder.getTotalQuantity()).isNull();
    }

    @Test
    @DisplayName("품목 목록은 밖에서 바꿀 수 없다")
    void lines_unmodifiable() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        assertThatThrownBy(() -> salesOrder.getLines().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("임시저장하면 DRAFT 상태이고 요청 시각은 저장 시각이다")
    void draft() {
        SalesOrder salesOrder = draft(List.of(line("OIL-FLT-001", "오일필터", "3200", 2)));

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.DRAFT);
        assertThat(salesOrder.getRequestedAt()).isEqualTo(NOW);
        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getLineNo).containsExactly(1);
        assertThat(salesOrder.getTotalAmount()).isEqualByComparingTo("6400");
    }

    @Test
    @DisplayName("초안 수정으로 품목을 바꾸면 라인 번호를 다시 매기고 합계를 다시 계산한다")
    void revise_replaceLines() {
        SalesOrder salesOrder = draft(List.of(
                line("OIL-FLT-001", "오일필터", "EA", "3200", 10, SalesOrderPriority.URGENT),
                line("BRK-PAD-FR-001", "브레이크 패드 (전륜)", "SET", "38500", 5, null)));

        salesOrder.revise(TODAY.plusDays(10), "수정",
                List.of(line("BAT-12V-60", "배터리 12V 60Ah", "95000", 2)), NOW);

        assertThat(salesOrder.getRequestedDeliveryDate()).isEqualTo(TODAY.plusDays(10));
        assertThat(salesOrder.getNote()).isEqualTo("수정");
        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getLineNo).containsExactly(1);
        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getSku).containsExactly("BAT-12V-60");
        assertThat(salesOrder.isUrgent()).isFalse();
        assertThat(salesOrder.getTotalQuantity()).isEqualTo(2L);
        assertThat(salesOrder.getTotalAmount()).isEqualByComparingTo("190000");
    }

    @Test
    @DisplayName("초안 수정으로 품목을 늘리면 뒤에 라인 번호를 이어서 매긴다")
    void revise_addLines() {
        SalesOrder salesOrder = draft(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        salesOrder.revise(TODAY.plusDays(7), null, List.of(
                line("OIL-FLT-001", "오일필터", "3200", 3),
                line("WSH-FLU-2L", "워셔액 2L", "4500", 2)), NOW);

        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getLineNo).containsExactly(1, 2);
        assertThat(salesOrder.getTotalQuantity()).isEqualTo(5L);
        assertThat(salesOrder.getTotalAmount()).isEqualByComparingTo("18600");
    }

    @Test
    @DisplayName("초안 수정에서 품목을 보내지 않으면 품목은 그대로다")
    void revise_keepLines() {
        SalesOrder salesOrder = draft(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        salesOrder.revise(TODAY.plusDays(3), "비고만", null, NOW);

        assertThat(salesOrder.getNote()).isEqualTo("비고만");
        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getSku).containsExactly("OIL-FLT-001");
    }

    @Test
    @DisplayName("초안 수정에서 품목 하나가 잘못되면 기존 품목은 그대로 남는다")
    void revise_invalidLineKeepsLines() {
        SalesOrder salesOrder = draft(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        assertError(() -> salesOrder.revise(TODAY.plusDays(7), null, List.of(
                line("OIL-FLT-001", "오일필터", "3200", 5),
                line("WSH-FLU-2L", "워셔액 2L", "4500", 0)), NOW), ErrorCode.INVALID_REQUEST);
        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getQuantity).containsExactly(1);
    }

    @Test
    @DisplayName("초안 수정의 도착 희망일도 오늘 ~ 60일 이후여야 한다")
    void revise_deliveryDateOutOfRange() {
        SalesOrder salesOrder = draft(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        assertError(() -> salesOrder.revise(TODAY.minusDays(1), null, null, NOW), ErrorCode.INVALID_REQUEST);
    }

    @Test
    @DisplayName("작성 중이 아닌 요청서는 초안 수정할 수 없다")
    void revise_notDraft() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        assertError(() -> salesOrder.revise(TODAY.plusDays(7), null, null, NOW),
                ErrorCode.SALES_ORDER_INVALID_STATUS);
    }

    @Test
    @DisplayName("도착 희망일이 지난 초안도 비고만 수정할 수 있고, 그대로 제출하면 400이다")
    void revise_noteOnlyWhenDeliveryDatePassed() {
        SalesOrder salesOrder = draft(TODAY.plusDays(1), List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        LocalDateTime later = NOW.plusDays(3);

        salesOrder.revise(null, "비고만 수정", null, later);

        assertThat(salesOrder.getNote()).isEqualTo("비고만 수정");
        assertThat(salesOrder.getRequestedDeliveryDate()).isEqualTo(TODAY.plusDays(1));
        assertError(() -> salesOrder.submit(later), ErrorCode.INVALID_REQUEST);
        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.DRAFT);
    }

    @Test
    @DisplayName("제출하면 REQUESTED가 되고 요청 시각이 제출 시각으로 바뀐다")
    void submit() {
        SalesOrder salesOrder = draft(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        LocalDateTime submittedAt = NOW.plusDays(1);

        salesOrder.submit(submittedAt);

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
        assertThat(salesOrder.getRequestedAt()).isEqualTo(submittedAt);
    }

    @Test
    @DisplayName("임시저장한 사이 도착 희망일이 지났으면 제출할 수 없다")
    void submit_deliveryDatePassed() {
        SalesOrder salesOrder = draft(TODAY.plusDays(1), List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        assertError(() -> salesOrder.submit(NOW.plusDays(2)), ErrorCode.INVALID_REQUEST);
        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.DRAFT);
    }

    @Test
    @DisplayName("작성 중이 아닌 요청서는 제출할 수 없다")
    void submit_notDraft() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        assertError(() -> salesOrder.submit(NOW), ErrorCode.SALES_ORDER_INVALID_STATUS);
    }

    @ParameterizedTest
    @EnumSource(value = SalesOrderStatus.class, names = {"DRAFT", "REQUESTED"})
    @DisplayName("승인 전 요청서를 취소하면 CANCELLED가 되고 취소 정보가 남는다")
    void cancel(SalesOrderStatus status) {
        List<RequestLine> lines = List.of(line("OIL-FLT-001", "오일필터", "3200", 1));
        SalesOrder salesOrder = status == SalesOrderStatus.DRAFT ? draft(lines) : request(lines);
        LocalDateTime cancelledAt = NOW.plusHours(1);

        salesOrder.cancel("BR002", "김지점", cancelledAt, "중복 요청");

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.CANCELLED);
        assertThat(salesOrder.getCancelledBy()).isEqualTo("BR002");
        assertThat(salesOrder.getCancelledByName()).isEqualTo("김지점");
        assertThat(salesOrder.getCancelledAt()).isEqualTo(cancelledAt);
        assertThat(salesOrder.getCancelReason()).isEqualTo("중복 요청");
        assertThat(salesOrder.getCancelledBySide()).isEqualTo(SalesOrderCancelSide.BRANCH);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    @DisplayName("취소 사유가 비어 있으면 취소할 수 없다")
    void cancel_blankReason(String reason) {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        assertError(() -> salesOrder.cancel("BR001", "이상철", NOW, reason), ErrorCode.INVALID_REQUEST);
        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
    }

    @Test
    @DisplayName("이미 취소한 요청서는 다시 취소할 수 없다")
    void cancel_alreadyCancelled() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        salesOrder.cancel("BR001", "이상철", NOW, "중복 요청");

        assertError(() -> salesOrder.cancel("BR001", "이상철", NOW, "다시 취소"),
                ErrorCode.SALES_ORDER_INVALID_STATUS);
    }

    @Test
    @DisplayName("승인을 시작하면 APPROVING이 되고 재고를 잡을 본사 창고가 정해진다")
    void startApproving() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        salesOrder.startApproving("WH-HQ-001");

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.APPROVING);
        assertThat(salesOrder.getFromWarehouseCode()).isEqualTo("WH-HQ-001");
        assertThat(salesOrder.getReservationId()).isNull();
        assertThat(salesOrder.getApprovedBy()).isNull();
    }

    @Test
    @DisplayName("승인 처리 중에 다시 승인을 시작하면 처음 정한 창고 그대로 APPROVING에 남는다")
    void startApproving_again() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        salesOrder.startApproving("WH-HQ-001");

        salesOrder.startApproving("WH-HQ-002");

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.APPROVING);
        assertThat(salesOrder.getFromWarehouseCode()).isEqualTo("WH-HQ-001");
    }

    @Test
    @DisplayName("작성 중·승인·반려·취소된 요청서는 승인을 시작할 수 없다")
    void startApproving_invalidStatus() {
        SalesOrder draft = draft(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        SalesOrder approved = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));
        SalesOrder rejected = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        rejected.reject("HQ002", "박철수", NOW, "재고 부족");
        SalesOrder cancelled = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        cancelled.cancel("BR001", "이상철", NOW, "중복 요청");

        for (SalesOrder salesOrder : List.of(draft, approved, rejected, cancelled)) {
            SalesOrderStatus before = salesOrder.getStatus();
            assertError(() -> salesOrder.startApproving("WH-HQ-001"), ErrorCode.SALES_ORDER_INVALID_STATUS);
            assertThat(salesOrder.getStatus()).isEqualTo(before);
        }
    }

    @Test
    @DisplayName("승인 처리 중인 요청서를 승인하면 APPROVED가 되고 예약 ID와 승인 정보가 남는다")
    void approve() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        salesOrder.startApproving("WH-HQ-001");
        LocalDateTime approvedAt = NOW.plusHours(1);

        salesOrder.approve(7L, "HQ002", "박철수", approvedAt);

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.APPROVED);
        assertThat(salesOrder.getFromWarehouseCode()).isEqualTo("WH-HQ-001");
        assertThat(salesOrder.getReservationId()).isEqualTo(7L);
        assertThat(salesOrder.getApprovedBy()).isEqualTo("HQ002");
        assertThat(salesOrder.getApprovedByName()).isEqualTo("박철수");
        assertThat(salesOrder.getApprovedAt()).isEqualTo(approvedAt);
        assertThat(salesOrder.getRejectedBy()).isNull();
    }

    @Test
    @DisplayName("승인을 시작하지 않은 요청서는 바로 승인할 수 없다")
    void approve_notApproving() {
        SalesOrder requested = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        SalesOrder draft = draft(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        assertError(() -> requested.approve(7L, "HQ002", "박철수", NOW), ErrorCode.SALES_ORDER_INVALID_STATUS);
        assertError(() -> draft.approve(7L, "HQ002", "박철수", NOW), ErrorCode.SALES_ORDER_INVALID_STATUS);
        assertThat(requested.getStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
        assertThat(draft.getStatus()).isEqualTo(SalesOrderStatus.DRAFT);
    }

    @Test
    @DisplayName("이미 승인한 요청서는 다시 승인하거나 반려할 수 없다")
    void approve_alreadyApproved() {
        SalesOrder salesOrder = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));

        assertError(() -> salesOrder.approve(8L, "HQ002", "박철수", NOW), ErrorCode.SALES_ORDER_INVALID_STATUS);
        assertError(() -> salesOrder.reject("HQ002", "박철수", NOW, "재고 부족"), ErrorCode.SALES_ORDER_INVALID_STATUS);
        assertThat(salesOrder.getReservationId()).isEqualTo(7L);
    }

    @Test
    @DisplayName("승인을 시작할 때마다 결과를 기다리는 시도가 하나씩 늘고, 승인 대기에서 시작하면 시도 기록을 새로 시작한다")
    void startApproving_countsPendingAttempts() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        salesOrder.startApproving("WH-HQ-001");
        assertThat(salesOrder.getApprovalPending()).isEqualTo(1);
        assertThat(salesOrder.isApprovalUnknown()).isFalse();

        salesOrder.startApproving("WH-HQ-001");
        assertThat(salesOrder.getApprovalPending()).isEqualTo(2);
    }

    @Test
    @DisplayName("하나뿐인 시도가 거절되면 승인 대기로 돌아가고 창고·시도 기록이 지워져 취소할 수 있다")
    void finishApprovalRejected_onlyAttempt() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        salesOrder.startApproving("WH-HQ-001");

        salesOrder.finishApprovalRejected(false);

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
        assertThat(salesOrder.getFromWarehouseCode()).isNull();
        assertThat(salesOrder.getApprovalPending()).isZero();
        salesOrder.cancel("BR001", "이상철", NOW, "중복 요청");
        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.CANCELLED);
    }

    @Test
    @DisplayName("두 시도가 모두 거절되면 첫 거절에서는 승인 처리 중으로 남고, 마지막 거절에서 승인 대기로 돌아간다")
    void finishApprovalRejected_allAttemptsRejected() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        salesOrder.startApproving("WH-HQ-001");
        salesOrder.startApproving("WH-HQ-001");

        salesOrder.finishApprovalRejected(false);
        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.APPROVING);
        assertThat(salesOrder.getApprovalPending()).isEqualTo(1);

        salesOrder.finishApprovalRejected(false);
        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
    }

    @Test
    @DisplayName("결과를 모르고 끝난 시도가 있었으면 나중 시도가 거절돼도 승인 처리 중으로 남는다")
    void finishApprovalRejected_afterUnknown() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        salesOrder.startApproving("WH-HQ-001");
        salesOrder.finishApprovalUnknown();
        salesOrder.startApproving("WH-HQ-001");

        salesOrder.finishApprovalRejected(false);

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.APPROVING);
        assertThat(salesOrder.isApprovalUnknown()).isTrue();
        assertThat(salesOrder.getApprovalPending()).isZero();
        assertThat(salesOrder.getFromWarehouseCode()).isEqualTo("WH-HQ-001");
    }

    @Test
    @DisplayName("해제된 예약으로 거절되면 다른 시도가 진행 중이거나 결과를 몰라도 승인 대기로 돌아간다")
    void finishApprovalRejected_reservationReleased() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        salesOrder.startApproving("WH-HQ-001");
        salesOrder.finishApprovalUnknown();
        salesOrder.startApproving("WH-HQ-001");
        salesOrder.startApproving("WH-HQ-001");

        salesOrder.finishApprovalRejected(true);

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
        assertThat(salesOrder.getApprovalPending()).isZero();
        assertThat(salesOrder.isApprovalUnknown()).isFalse();
    }

    @Test
    @DisplayName("승인 처리 중이 아니면 시도가 끝나도 아무것도 바뀌지 않는다")
    void finishApproval_notApproving() {
        SalesOrder approved = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));
        SalesOrder requested = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        approved.finishApprovalRejected(true);
        approved.finishApprovalUnknown();
        requested.finishApprovalRejected(false);

        assertThat(approved.getStatus()).isEqualTo(SalesOrderStatus.APPROVED);
        assertThat(approved.isApprovalUnknown()).isFalse();
        assertThat(requested.getStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
    }

    @Test
    @DisplayName("승인되면 시도 기록이 지워진다")
    void approve_clearsAttempts() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        salesOrder.startApproving("WH-HQ-001");
        salesOrder.finishApprovalUnknown();
        salesOrder.startApproving("WH-HQ-001");

        salesOrder.approve(7L, "HQ002", "박철수", NOW);

        assertThat(salesOrder.getApprovalPending()).isZero();
        assertThat(salesOrder.isApprovalUnknown()).isFalse();
    }

    @Test
    @DisplayName("승인 처리 중인 요청서는 지점이 취소하거나 본사가 반려할 수 없다")
    void cancelAndReject_approving() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        salesOrder.startApproving("WH-HQ-001");

        assertError(() -> salesOrder.cancel("BR001", "이상철", NOW, "필요 없음"), ErrorCode.SALES_ORDER_APPROVING);
        assertError(() -> salesOrder.reject("HQ002", "박철수", NOW, "재고 부족"), ErrorCode.SALES_ORDER_APPROVING);
        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.APPROVING);
    }

    @Test
    @DisplayName("승인 대기 요청서를 반려하면 REJECTED가 되고 반려 정보가 남는다")
    void reject() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        LocalDateTime rejectedAt = NOW.plusHours(1);

        salesOrder.reject("HQ002", "박철수", rejectedAt, "재고 부족");

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.REJECTED);
        assertThat(salesOrder.getRejectedBy()).isEqualTo("HQ002");
        assertThat(salesOrder.getRejectedByName()).isEqualTo("박철수");
        assertThat(salesOrder.getRejectedAt()).isEqualTo(rejectedAt);
        assertThat(salesOrder.getRejectReason()).isEqualTo("재고 부족");
        assertThat(salesOrder.getApprovedBy()).isNull();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    @DisplayName("반려 사유가 비어 있으면 반려할 수 없다")
    void reject_blankReason(String reason) {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        assertError(() -> salesOrder.reject("HQ002", "박철수", NOW, reason), ErrorCode.INVALID_REQUEST);
        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
    }

    @Test
    @DisplayName("취소된 요청서는 반려할 수 없다")
    void reject_cancelled() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        salesOrder.cancel("BR001", "이상철", NOW, "중복 요청");

        assertError(() -> salesOrder.reject("HQ002", "박철수", NOW, "재고 부족"), ErrorCode.SALES_ORDER_INVALID_STATUS);
    }

    @Test
    @DisplayName("승인된 요청서는 지점이 취소할 수 없다")
    void cancel_afterApproved() {
        SalesOrder salesOrder = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));

        assertError(() -> salesOrder.cancel("BR001", "이상철", NOW, "필요 없음"), ErrorCode.SALES_ORDER_INVALID_STATUS);
    }

    @Test
    @DisplayName("승인된 요청서를 출고하면 SHIPPED가 되고 출고를 시작한 사람·시각이 남는다")
    void ship() {
        SalesOrder salesOrder = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));
        LocalDateTime shippedAt = NOW.plusDays(1);

        salesOrder.startShipping("HQ003", "최민수", shippedAt,
                new ShippingInfo(TODAY, " 6123-4567-8901 ", " 오후 자체 트럭 배송 "));
        salesOrder.ship();

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.SHIPPED);
        assertThat(salesOrder.getShippedBy()).isEqualTo("HQ003");
        assertThat(salesOrder.getShippedByName()).isEqualTo("최민수");
        assertThat(salesOrder.getShippedAt()).isEqualTo(shippedAt);
        assertThat(salesOrder.getShippedDate()).isEqualTo(TODAY);
        assertThat(salesOrder.getTrackingNumber()).isEqualTo("6123-4567-8901");
        assertThat(salesOrder.getShipMemo()).isEqualTo("오후 자체 트럭 배송");
        assertThat(salesOrder.getReservationId()).isEqualTo(7L);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    @DisplayName("송장번호·출고 메모를 비워 출고하면 null로 남는다")
    void startShipping_blankOptionalFields(String blank) {
        SalesOrder salesOrder = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));

        salesOrder.startShipping("HQ003", "최민수", NOW, new ShippingInfo(TODAY, blank, blank));

        assertThat(salesOrder.getShippedDate()).isEqualTo(TODAY);
        assertThat(salesOrder.getTrackingNumber()).isNull();
        assertThat(salesOrder.getShipMemo()).isNull();
    }

    @Test
    @DisplayName("출고 일자가 없거나 오늘보다 뒤면 출고를 시작할 수 없다")
    void startShipping_invalidShippedDate() {
        SalesOrder salesOrder = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));

        assertError(() -> salesOrder.startShipping("HQ003", "최민수", NOW, null), ErrorCode.INVALID_REQUEST);
        assertError(() -> salesOrder.startShipping("HQ003", "최민수", NOW, new ShippingInfo(null, null, null)),
                ErrorCode.INVALID_REQUEST);
        assertError(() -> salesOrder.startShipping("HQ003", "최민수", NOW, new ShippingInfo(TODAY.plusDays(1), null, null)),
                ErrorCode.INVALID_REQUEST);

        assertThat(salesOrder.isShippingStarted()).isFalse();
        assertThat(salesOrder.getShippedDate()).isNull();
    }

    @Test
    @DisplayName("출고 일자가 승인일 당일이면 출고를 시작할 수 있다")
    void startShipping_onApprovalDate() {
        SalesOrder salesOrder = approvedAt(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))),
                NOW.minusDays(2).withHour(23));

        salesOrder.startShipping("HQ003", "최민수", NOW, new ShippingInfo(TODAY.minusDays(2), null, null));

        assertThat(salesOrder.getShippedDate()).isEqualTo(TODAY.minusDays(2));
    }

    @Test
    @DisplayName("출고 일자가 승인일 전날이면 출고를 시작할 수 없다")
    void startShipping_beforeApprovalDate() {
        SalesOrder salesOrder = approvedAt(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))),
                NOW.minusDays(2).withHour(0));

        assertError(() -> salesOrder.startShipping("HQ003", "최민수", NOW, new ShippingInfo(TODAY.minusDays(3), null, null)),
                ErrorCode.INVALID_REQUEST);

        assertThat(salesOrder.isShippingStarted()).isFalse();
    }

    @Test
    @DisplayName("승인 시각이 없는 예전 요청서는 승인일을 검사하지 않는다")
    void startShipping_withoutApprovedAt() {
        SalesOrder salesOrder = approvedAt(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))), null);

        salesOrder.startShipping("HQ003", "최민수", NOW, new ShippingInfo(TODAY.minusDays(30), null, null));

        assertThat(salesOrder.getShippedDate()).isEqualTo(TODAY.minusDays(30));
    }

    @Test
    @DisplayName("송장번호가 50자, 출고 메모가 500자를 넘으면 출고를 시작할 수 없다")
    void startShipping_tooLong() {
        SalesOrder salesOrder = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));

        assertError(() -> salesOrder.startShipping("HQ003", "최민수", NOW, new ShippingInfo(TODAY, "1".repeat(51), null)),
                ErrorCode.INVALID_REQUEST);
        assertError(() -> salesOrder.startShipping("HQ003", "최민수", NOW, new ShippingInfo(TODAY, null, "가".repeat(501))),
                ErrorCode.INVALID_REQUEST);
        salesOrder.startShipping("HQ003", "최민수", NOW, new ShippingInfo(TODAY, "1".repeat(50), "가".repeat(500)));

        assertThat(salesOrder.getTrackingNumber()).hasSize(50);
        assertThat(salesOrder.getShipMemo()).hasSize(500);
    }

    @Test
    @DisplayName("승인 대기·승인 처리 중·이미 출고된 요청서는 출고할 수 없다")
    void ship_notApproved() {
        SalesOrder requested = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        SalesOrder approving = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        approving.startApproving("WH-HQ-001");
        SalesOrder shipped = shipped(approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)))));

        for (SalesOrder salesOrder : List.of(requested, approving, shipped)) {
            SalesOrderStatus before = salesOrder.getStatus();
            assertError(() -> salesOrder.startShipping("HQ003", "최민수", NOW, shipping()),
                    ErrorCode.SALES_ORDER_INVALID_STATUS);
            assertError(salesOrder::ship, ErrorCode.SALES_ORDER_INVALID_STATUS);
            assertThat(salesOrder.getStatus()).isEqualTo(before);
        }
    }

    @Test
    @DisplayName("이미 출고를 시작했으면 다른 직원이 다시 시작해도 처음 출고자·시각이 남는다")
    void startShipping_again() {
        SalesOrder salesOrder = approvedAt(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))), NOW.minusDays(3));
        salesOrder.startShipping("HQ003", "최민수", NOW, new ShippingInfo(TODAY, "6123-4567-8901", "첫 메모"));

        salesOrder.startShipping("HQ004", "김재고", NOW.plusMinutes(5),
                new ShippingInfo(TODAY.minusDays(1), "9999-0000-1111", "다른 메모"));

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.APPROVED);
        assertThat(salesOrder.isShippingStarted()).isTrue();
        assertThat(salesOrder.getShippedBy()).isEqualTo("HQ003");
        assertThat(salesOrder.getShippedByName()).isEqualTo("최민수");
        assertThat(salesOrder.getShippedAt()).isEqualTo(NOW);
        assertThat(salesOrder.getShippedDate()).isEqualTo(TODAY);
        assertThat(salesOrder.getTrackingNumber()).isEqualTo("6123-4567-8901");
        assertThat(salesOrder.getShipMemo()).isEqualTo("첫 메모");
    }

    @Test
    @DisplayName("출고를 시작하지 않은 요청서는 바로 출고 완료할 수 없다")
    void ship_notStarted() {
        SalesOrder salesOrder = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));

        assertError(salesOrder::ship, ErrorCode.SALES_ORDER_INVALID_STATUS);
        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.APPROVED);
    }

    @Test
    @DisplayName("출고된 요청서는 지점이 취소할 수 없다")
    void cancel_afterShipped() {
        SalesOrder salesOrder = shipped(approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)))));

        assertError(() -> salesOrder.cancel("BR001", "이상철", NOW, "필요 없음"), ErrorCode.SALES_ORDER_INVALID_STATUS);
    }

    @Test
    @DisplayName("출고된 요청서를 지점이 도착 확인하면 RECEIVED가 되고 도착 확인을 시작한 사람·시각이 남는다")
    void receive() {
        SalesOrder salesOrder = shipped(approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)))));
        LocalDateTime receivedAt = NOW.plusDays(2);

        salesOrder.startReceiving("BR002", "김지점", receivedAt, asShipped(salesOrder));
        salesOrder.receive();

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.RECEIVED);
        assertThat(salesOrder.getReceivedBy()).isEqualTo("BR002");
        assertThat(salesOrder.getReceivedByName()).isEqualTo("김지점");
        assertThat(salesOrder.getReceivedAt()).isEqualTo(receivedAt);
        assertThat(salesOrder.getShippedBy()).isEqualTo("HQ003");
    }

    @Test
    @DisplayName("이미 도착 확인을 시작했으면 다른 직원이 다시 시작해도 처음 수령자·시각이 남는다")
    void startReceiving_again() {
        SalesOrder salesOrder = shipped(approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)))));
        salesOrder.startReceiving("BR002", "김지점", NOW, asShipped(salesOrder));

        salesOrder.startReceiving("BR003", "박지점", NOW.plusMinutes(5), asShipped(salesOrder));

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.SHIPPED);
        assertThat(salesOrder.isReceivingStarted()).isTrue();
        assertThat(salesOrder.getReceivedBy()).isEqualTo("BR002");
        assertThat(salesOrder.getReceivedByName()).isEqualTo("김지점");
        assertThat(salesOrder.getReceivedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("승인 대기·출고 대기·이미 도착한 요청서는 도착 확인할 수 없다")
    void receive_notShipped() {
        SalesOrder requested = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        SalesOrder approved = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));
        SalesOrder received = received(shipped(approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))))));

        for (SalesOrder salesOrder : List.of(requested, approved, received)) {
            SalesOrderStatus before = salesOrder.getStatus();
            assertError(() -> salesOrder.startReceiving("BR002", "김지점", NOW, asShipped(salesOrder)),
                    ErrorCode.SALES_ORDER_INVALID_STATUS);
            assertError(salesOrder::receive, ErrorCode.SALES_ORDER_INVALID_STATUS);
            assertThat(salesOrder.getStatus()).isEqualTo(before);
        }
    }

    @Test
    @DisplayName("도착 확인을 시작하지 않은 요청서는 바로 도착 완료할 수 없다")
    void receive_notStarted() {
        SalesOrder salesOrder = shipped(approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)))));

        assertError(salesOrder::receive, ErrorCode.SALES_ORDER_INVALID_STATUS);
        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.SHIPPED);
    }

    @Test
    @DisplayName("도착 수량이 출고 수량과 다르면 차이 사유와 함께 품목별 도착 수량이 남는다")
    void startReceiving_withDiscrepancy() {
        SalesOrder salesOrder = shipped(approved(request(List.of(
                line("OIL-FLT-001", "오일필터", "3200", 3),
                line("AIR-FLT-001", "에어필터", "8000", 1)))));

        salesOrder.startReceiving("BR002", "김지점", NOW, new ArrivalCheck(
                Map.of("OIL-FLT-001", 2, "AIR-FLT-001", 0), ArrivalDiscrepancyReason.MISSING, "박스 하나 누락"));
        salesOrder.receive();

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.RECEIVED);
        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getReceivedQuantity).containsExactly(2, 0);
        assertThat(salesOrder.getReceiveDiscrepancyReason()).isEqualTo(ArrivalDiscrepancyReason.MISSING);
        assertThat(salesOrder.getReceiveMemo()).isEqualTo("박스 하나 누락");
    }

    @Test
    @DisplayName("출고 수량대로 도착하면 차이 사유 없이 도착 수량이 출고 수량과 같게 남고 빈 메모는 저장하지 않는다")
    void startReceiving_asShipped() {
        SalesOrder salesOrder = shipped(approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 3)))));

        salesOrder.startReceiving("BR002", "김지점", NOW,
                new ArrivalCheck(Map.of("OIL-FLT-001", 3), null, "  "));

        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getReceivedQuantity).containsExactly(3);
        assertThat(salesOrder.getReceiveDiscrepancyReason()).isNull();
        assertThat(salesOrder.getReceiveMemo()).isNull();
    }

    @Test
    @DisplayName("도착 검수 내용이 규칙에 맞지 않으면 400이고 도착 확인이 시작되지 않는다")
    void startReceiving_invalidArrival() {
        Map<String, Integer> extraSku = new HashMap<>(Map.of("OIL-FLT-001", 3, "AIR-FLT-001", 1));
        extraSku.put("BRK-PAD-001", 1);
        List<ArrivalCheck> invalidArrivals = List.of(
                new ArrivalCheck(null, null, null),
                new ArrivalCheck(Map.of("OIL-FLT-001", 4, "AIR-FLT-001", 1), null, null),
                new ArrivalCheck(Map.of("OIL-FLT-001", -1, "AIR-FLT-001", 1), ArrivalDiscrepancyReason.MISSING, null),
                new ArrivalCheck(Map.of("OIL-FLT-001", 3), null, null),
                new ArrivalCheck(extraSku, null, null),
                new ArrivalCheck(Map.of("OIL-FLT-001", 3, "BRK-PAD-001", 1), null, null),
                new ArrivalCheck(Map.of("OIL-FLT-001", 2, "AIR-FLT-001", 1), null, null),
                new ArrivalCheck(Map.of("OIL-FLT-001", 3, "AIR-FLT-001", 1), ArrivalDiscrepancyReason.DAMAGED, null),
                new ArrivalCheck(Map.of("OIL-FLT-001", 2, "AIR-FLT-001", 1), ArrivalDiscrepancyReason.OTHER, null),
                new ArrivalCheck(Map.of("OIL-FLT-001", 2, "AIR-FLT-001", 1), ArrivalDiscrepancyReason.OTHER, " "),
                new ArrivalCheck(Map.of("OIL-FLT-001", 3, "AIR-FLT-001", 1), null, "a".repeat(501)));

        for (ArrivalCheck arrival : invalidArrivals) {
            SalesOrder salesOrder = shipped(approved(request(List.of(
                    line("OIL-FLT-001", "오일필터", "3200", 3),
                    line("AIR-FLT-001", "에어필터", "8000", 1)))));

            assertError(() -> salesOrder.startReceiving("BR002", "김지점", NOW, arrival), ErrorCode.INVALID_REQUEST);
            assertThat(salesOrder.isReceivingStarted()).isFalse();
            assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getReceivedQuantity).containsOnlyNulls();
        }
    }

    @Test
    @DisplayName("도착 확인을 시작한 뒤 다른 도착 수량이나 차이 사유로 다시 확인하면 409이고 처음 내용이 남는다")
    void startReceiving_againWithDifferentArrival() {
        SalesOrder salesOrder = shipped(approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 3)))));
        salesOrder.startReceiving("BR002", "김지점", NOW,
                new ArrivalCheck(Map.of("OIL-FLT-001", 2), ArrivalDiscrepancyReason.DAMAGED, null));

        List<ArrivalCheck> differentArrivals = List.of(
                new ArrivalCheck(Map.of("OIL-FLT-001", 1), ArrivalDiscrepancyReason.DAMAGED, null),
                new ArrivalCheck(Map.of("OIL-FLT-001", 2), ArrivalDiscrepancyReason.MISSING, null),
                new ArrivalCheck(Map.of("OIL-FLT-001", 2), ArrivalDiscrepancyReason.DAMAGED, "포장 찢어짐"),
                new ArrivalCheck(Map.of("OIL-FLT-001", 3), null, null));
        for (ArrivalCheck arrival : differentArrivals) {
            assertError(() -> salesOrder.startReceiving("BR003", "박지점", NOW.plusMinutes(5), arrival),
                    ErrorCode.SALES_ORDER_ARRIVAL_MISMATCH);
        }
        salesOrder.startReceiving("BR003", "박지점", NOW.plusMinutes(5),
                new ArrivalCheck(Map.of("OIL-FLT-001", 2), ArrivalDiscrepancyReason.DAMAGED, ""));

        assertThat(salesOrder.getReceivedBy()).isEqualTo("BR002");
        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getReceivedQuantity).containsExactly(2);
        assertThat(salesOrder.getReceiveDiscrepancyReason()).isEqualTo(ArrivalDiscrepancyReason.DAMAGED);
        assertThat(salesOrder.getReceiveMemo()).isNull();
    }

    @Test
    @DisplayName("도착 확인 시작을 취소하면 처음 수령자·도착 수량·차이 사유·메모가 지워지고, 다른 내용으로 다시 시작할 수 있다")
    void cancelReceiving() {
        SalesOrder salesOrder = shipped(approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 3)))));
        salesOrder.startReceiving("BR002", "김지점", NOW,
                new ArrivalCheck(Map.of("OIL-FLT-001", 2), ArrivalDiscrepancyReason.OTHER, "라벨 훼손"));

        salesOrder.cancelReceiving();

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.SHIPPED);
        assertThat(salesOrder.isReceivingStarted()).isFalse();
        assertThat(salesOrder.getReceivedByName()).isNull();
        assertThat(salesOrder.getReceivedAt()).isNull();
        assertThat(salesOrder.getReceiveDiscrepancyReason()).isNull();
        assertThat(salesOrder.getReceiveMemo()).isNull();
        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getReceivedQuantity).containsOnlyNulls();

        salesOrder.startReceiving("BR003", "박지점", NOW.plusMinutes(5), asShipped(salesOrder));
        salesOrder.receive();

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.RECEIVED);
        assertThat(salesOrder.getReceivedBy()).isEqualTo("BR003");
        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getReceivedQuantity).containsExactly(3);
        assertThat(salesOrder.getReceiveDiscrepancyReason()).isNull();
    }

    @Test
    @DisplayName("배송 중이 아닌 요청서는 도착 확인 시작을 취소할 수 없다")
    void cancelReceiving_notShipped() {
        SalesOrder salesOrder = received(shipped(approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))))));

        assertError(salesOrder::cancelReceiving, ErrorCode.SALES_ORDER_INVALID_STATUS);
        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.RECEIVED);
        assertThat(salesOrder.getReceivedBy()).isEqualTo("BR002");
    }

    @Test
    @DisplayName("시작 기록이 지워졌거나 다른 내용으로 다시 시작됐어도, 지점 재고에 반영된 시도의 수령자·검수 내용으로 맞춘 뒤 도착 완료한다")
    void recordAcceptedArrival() {
        ArrivalCheck accepted = new ArrivalCheck(Map.of("OIL-FLT-001", 2), ArrivalDiscrepancyReason.DAMAGED, "포장 찢어짐");

        SalesOrder cleared = shipped(approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 3)))));
        cleared.startReceiving("BR002", "김지점", NOW, accepted);
        cleared.cancelReceiving();
        SalesOrder restarted = shipped(approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 3)))));
        restarted.startReceiving("BR003", "박지점", NOW.plusMinutes(5), asShipped(restarted));

        for (SalesOrder salesOrder : List.of(cleared, restarted)) {
            salesOrder.recordAcceptedArrival("BR002", "김지점", NOW, accepted);
            salesOrder.receive();

            assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.RECEIVED);
            assertThat(salesOrder.getReceivedBy()).isEqualTo("BR002");
            assertThat(salesOrder.getReceivedByName()).isEqualTo("김지점");
            assertThat(salesOrder.getReceivedAt()).isEqualTo(NOW);
            assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getReceivedQuantity).containsExactly(2);
            assertThat(salesOrder.getReceiveDiscrepancyReason()).isEqualTo(ArrivalDiscrepancyReason.DAMAGED);
            assertThat(salesOrder.getReceiveMemo()).isEqualTo("포장 찢어짐");
        }
    }

    @Test
    @DisplayName("승인된 요청서를 본사가 취소하면 CANCELLED가 되고 처음 취소한 사람·시각·사유와 본사 취소가 남는다")
    void hqCancel() {
        SalesOrder salesOrder = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));
        LocalDateTime cancelledAt = NOW.plusHours(2);

        salesOrder.startHqCancel("HQ001", "김영희", cancelledAt, "지점 요청으로 출고 전 취소");
        salesOrder.hqCancel();

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.CANCELLED);
        assertThat(salesOrder.getCancelledBy()).isEqualTo("HQ001");
        assertThat(salesOrder.getCancelledByName()).isEqualTo("김영희");
        assertThat(salesOrder.getCancelledAt()).isEqualTo(cancelledAt);
        assertThat(salesOrder.getCancelReason()).isEqualTo("지점 요청으로 출고 전 취소");
        assertThat(salesOrder.getCancelledBySide()).isEqualTo(SalesOrderCancelSide.HQ);
        assertThat(salesOrder.getReservationId()).isEqualTo(7L);
    }

    @Test
    @DisplayName("이미 본사 취소를 시작했으면 다른 직원이 다시 시작해도 처음 취소자·시각·사유가 남는다")
    void startHqCancel_again() {
        SalesOrder salesOrder = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));
        salesOrder.startHqCancel("HQ001", "김영희", NOW, "첫 사유");

        salesOrder.startHqCancel("ADMIN", "관리자", NOW.plusMinutes(5), "다른 사유");

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.APPROVED);
        assertThat(salesOrder.isHqCancelStarted()).isTrue();
        assertThat(salesOrder.getCancelledBy()).isEqualTo("HQ001");
        assertThat(salesOrder.getCancelledByName()).isEqualTo("김영희");
        assertThat(salesOrder.getCancelledAt()).isEqualTo(NOW);
        assertThat(salesOrder.getCancelReason()).isEqualTo("첫 사유");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    @DisplayName("본사 취소 사유가 비어 있으면 본사 취소를 시작할 수 없다")
    void startHqCancel_blankReason(String reason) {
        SalesOrder salesOrder = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));

        assertError(() -> salesOrder.startHqCancel("HQ001", "김영희", NOW, reason), ErrorCode.INVALID_REQUEST);
        assertThat(salesOrder.isHqCancelStarted()).isFalse();
    }

    @Test
    @DisplayName("승인 대기·승인 처리 중·출고·지점 취소된 요청서는 본사 취소를 시작할 수 없다")
    void startHqCancel_notApproved() {
        SalesOrder requested = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        SalesOrder approving = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        approving.startApproving("WH-HQ-001");
        SalesOrder shipped = shipped(approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)))));
        SalesOrder cancelled = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));
        cancelled.cancel("BR001", "이상철", NOW, "중복 요청");

        for (SalesOrder salesOrder : List.of(requested, approving, shipped, cancelled)) {
            SalesOrderStatus before = salesOrder.getStatus();
            assertError(() -> salesOrder.startHqCancel("HQ001", "김영희", NOW, "취소"),
                    ErrorCode.SALES_ORDER_INVALID_STATUS);
            assertError(salesOrder::hqCancel, ErrorCode.SALES_ORDER_INVALID_STATUS);
            assertThat(salesOrder.getStatus()).isEqualTo(before);
        }
    }

    @Test
    @DisplayName("출고를 시작한 요청서는 본사 취소를 시작할 수 없다")
    void startHqCancel_shippingStarted() {
        SalesOrder salesOrder = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));
        salesOrder.startShipping("HQ003", "최민수", NOW, shipping());

        assertError(() -> salesOrder.startHqCancel("HQ001", "김영희", NOW, "취소"), ErrorCode.SALES_ORDER_INVALID_STATUS);
        assertThat(salesOrder.isHqCancelStarted()).isFalse();
        assertThat(salesOrder.getCancelledBy()).isNull();
    }

    @Test
    @DisplayName("본사 취소를 시작한 요청서는 출고를 시작할 수 없다")
    void startShipping_hqCancelStarted() {
        SalesOrder salesOrder = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));
        salesOrder.startHqCancel("HQ001", "김영희", NOW, "취소");

        assertError(() -> salesOrder.startShipping("HQ003", "최민수", NOW, shipping()),
                ErrorCode.SALES_ORDER_INVALID_STATUS);
        assertThat(salesOrder.isShippingStarted()).isFalse();
    }

    @Test
    @DisplayName("본사 취소를 시작하지 않은 요청서는 바로 본사 취소를 끝낼 수 없다")
    void hqCancel_notStarted() {
        SalesOrder salesOrder = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));

        assertError(salesOrder::hqCancel, ErrorCode.SALES_ORDER_INVALID_STATUS);
        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.APPROVED);
    }

    @Test
    @DisplayName("본사 취소 시작 기록을 지우면 취소 정보가 비워지고 다시 출고할 수 있다")
    void abortHqCancel() {
        SalesOrder salesOrder = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));
        salesOrder.startHqCancel("HQ001", "김영희", NOW, "취소");

        salesOrder.abortHqCancel();

        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.APPROVED);
        assertThat(salesOrder.isHqCancelStarted()).isFalse();
        assertThat(salesOrder.getCancelledBy()).isNull();
        assertThat(salesOrder.getCancelledByName()).isNull();
        assertThat(salesOrder.getCancelledAt()).isNull();
        assertThat(salesOrder.getCancelReason()).isNull();
        assertThat(salesOrder.getCancelledBySide()).isNull();

        salesOrder.startShipping("HQ003", "최민수", NOW, shipping());
        salesOrder.ship();
        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.SHIPPED);
    }

    @Test
    @DisplayName("출고 대기가 아닌 요청서는 본사 취소 시작 기록을 지울 수 없다")
    void abortHqCancel_notApproved() {
        SalesOrder salesOrder = approved(request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1))));
        salesOrder.startHqCancel("HQ001", "김영희", NOW, "취소");
        salesOrder.hqCancel();

        assertError(salesOrder::abortHqCancel, ErrorCode.SALES_ORDER_INVALID_STATUS);
        assertThat(salesOrder.getCancelledBySide()).isEqualTo(SalesOrderCancelSide.HQ);
    }

    private SalesOrder request(List<RequestLine> lines) {
        return request(TODAY.plusDays(7), lines);
    }

    private SalesOrder request(LocalDate requestedDeliveryDate, List<RequestLine> lines) {
        return SalesOrder.request("SO-2026-0001", "WH-BR-001", "급함", "BR001", "이상철", NOW,
                requestedDeliveryDate, lines);
    }

    private SalesOrder approved(SalesOrder salesOrder) {
        salesOrder.startApproving("WH-HQ-001");
        salesOrder.approve(7L, "HQ002", "박철수", NOW);
        return salesOrder;
    }

    private SalesOrder approvedAt(SalesOrder salesOrder, LocalDateTime approvedAt) {
        salesOrder.startApproving("WH-HQ-001");
        salesOrder.approve(7L, "HQ002", "박철수", approvedAt);
        return salesOrder;
    }

    private SalesOrder shipped(SalesOrder salesOrder) {
        salesOrder.startShipping("HQ003", "최민수", NOW, shipping());
        salesOrder.ship();
        return salesOrder;
    }

    private ShippingInfo shipping() {
        return new ShippingInfo(TODAY, null, null);
    }

    private SalesOrder received(SalesOrder salesOrder) {
        salesOrder.startReceiving("BR002", "김지점", NOW, asShipped(salesOrder));
        salesOrder.receive();
        return salesOrder;
    }

    private ArrivalCheck asShipped(SalesOrder salesOrder) {
        return new ArrivalCheck(salesOrder.getLines().stream()
                .collect(Collectors.toMap(SalesOrderLine::getSku, SalesOrderLine::getQuantity)), null, null);
    }

    private RequestLine line(String sku, String name, String unitPrice, int quantity) {
        return line(sku, name, "EA", unitPrice, quantity, null);
    }

    private RequestLine line(String sku, String name, String unit, String unitPrice, int quantity,
                             SalesOrderPriority priority) {
        return new RequestLine(sku, name, unit, new BigDecimal(unitPrice), quantity, priority);
    }

    private void assertError(List<RequestLine> lines, ErrorCode errorCode) {
        assertThatThrownBy(() -> request(lines))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(errorCode);
    }

    private SalesOrder draft(List<RequestLine> lines) {
        return draft(TODAY.plusDays(7), lines);
    }

    private SalesOrder draft(LocalDate requestedDeliveryDate, List<RequestLine> lines) {
        return SalesOrder.draft("SO-2026-0001", "WH-BR-001", "급함", "BR001", "이상철", NOW,
                requestedDeliveryDate, lines);
    }

    private void assertError(ThrowingCallable action, ErrorCode errorCode) {
        assertThatThrownBy(action)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(errorCode);
    }
}