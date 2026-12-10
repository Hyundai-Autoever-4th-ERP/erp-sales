package erp.sales.salesorder;

import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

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

    private SalesOrder request(List<RequestLine> lines) {
        return request(TODAY.plusDays(7), lines);
    }

    private SalesOrder request(LocalDate requestedDeliveryDate, List<RequestLine> lines) {
        return SalesOrder.request("SO-2026-0001", "WH-BR-001", "급함", "BR001", "이상철", NOW,
                requestedDeliveryDate, lines);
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
}