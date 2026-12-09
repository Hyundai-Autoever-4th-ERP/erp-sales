package erp.sales.salesorder;

import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SalesOrderTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 9, 10, 0);

    @Test
    @DisplayName("요청서를 작성하면 REQUESTED 상태이고 품목은 적은 순서대로 라인 번호를 받는다")
    void request() {
        SalesOrder salesOrder = request(List.of(
                line("OIL-FLT-001", "오일필터", "3200", 10),
                line("AIR-FLT-002", "에어필터", "4500", 5)));

        assertThat(salesOrder.getSoNumber()).isEqualTo("SO-2026-0001");
        assertThat(salesOrder.getBranchCode()).isEqualTo("WH-BR-001");
        assertThat(salesOrder.getStatus()).isEqualTo(SalesOrderStatus.REQUESTED);
        assertThat(salesOrder.getRequestedBy()).isEqualTo("BR001");
        assertThat(salesOrder.getRequestedAt()).isEqualTo(NOW);
        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getLineNo).containsExactly(1, 2);
        assertThat(salesOrder.getLines()).extracting(SalesOrderLine::getSku).containsExactly("OIL-FLT-001", "AIR-FLT-002");
        assertThat(salesOrder.getLines().get(0).getNameSnapshot()).isEqualTo("오일필터");
        assertThat(salesOrder.getLines().get(0).getUnitPriceSnapshot()).isEqualByComparingTo("3200");
        assertThat(salesOrder.getLines().get(0).getQuantity()).isEqualTo(10);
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
    @DisplayName("품목 목록은 밖에서 바꿀 수 없다")
    void lines_unmodifiable() {
        SalesOrder salesOrder = request(List.of(line("OIL-FLT-001", "오일필터", "3200", 1)));

        assertThatThrownBy(() -> salesOrder.getLines().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private SalesOrder request(List<RequestLine> lines) {
        return SalesOrder.request("SO-2026-0001", "WH-BR-001", "급함", "BR001", "이상철", NOW, lines);
    }

    private RequestLine line(String sku, String name, String unitPrice, int quantity) {
        return new RequestLine(sku, name, new BigDecimal(unitPrice), quantity);
    }

    private void assertError(List<RequestLine> lines, ErrorCode errorCode) {
        assertThatThrownBy(() -> request(lines))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(errorCode);
    }
}