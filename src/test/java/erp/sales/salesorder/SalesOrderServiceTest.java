package erp.sales.salesorder;

import erp.sales.client.inventory.InventoryClient;
import erp.sales.client.item.ItemClient;
import erp.sales.client.item.ItemInfo;
import erp.sales.common.auth.AuthUser;
import erp.sales.common.auth.Role;
import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import erp.sales.salesorder.dto.request.SalesOrderCreateRequest;
import erp.sales.salesorder.dto.request.SalesOrderLineRequest;
import jakarta.persistence.EntityManager;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class SalesOrderServiceTest {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 9, 10, 30, 15);
    private static final Clock CLOCK = Clock.fixed(NOW.atZone(BUSINESS_ZONE).toInstant(), BUSINESS_ZONE);

    @Mock
    SalesOrderRepository salesOrderRepository;

    @Mock
    ItemClient itemClient;

    @Mock
    InventoryClient inventoryClient;

    @Mock
    EntityManager entityManager;

    @Mock
    PlatformTransactionManager transactionManager;

    SalesOrderService salesOrderService;

    @BeforeEach
    void setUp() {
        salesOrderService = new SalesOrderService(salesOrderRepository, itemClient, inventoryClient, CLOCK, entityManager,
                transactionManager);
        given(itemClient.findBySkus(anyCollection())).willReturn(Map.of("OIL-FLT-001",
                new ItemInfo("OIL-FLT-001", "오일필터", "EA", new BigDecimal("3200"), true)));
        given(salesOrderRepository.findMaxSoSequence(anyString(), anyInt())).willReturn(Optional.empty());
    }

    @Test
    @DisplayName("요청 번호 UNIQUE 위반이면 409 SALES_ORDER_NUMBER_CONFLICT로 바꾼다")
    void soNumberConflict() {
        given(salesOrderRepository.saveAndFlush(any())).willThrow(violation("23505", "sales_orders_so_number_key"));

        assertThatThrownBy(this::create)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.SALES_ORDER_NUMBER_CONFLICT);
    }

    @Test
    @DisplayName("요청 번호가 아닌 UNIQUE 위반은 그대로 던진다")
    void otherUniqueViolation() {
        DataIntegrityViolationException failure = violation("23505", "sales_order_lines_sales_order_id_line_no_key");
        given(salesOrderRepository.saveAndFlush(any())).willThrow(failure);

        assertThatThrownBy(this::create).isSameAs(failure);
    }

    @Test
    @DisplayName("NOT NULL 위반은 그대로 던진다")
    void notNullViolation() {
        DataIntegrityViolationException failure = violation("23502", null);
        given(salesOrderRepository.saveAndFlush(any())).willThrow(failure);

        assertThatThrownBy(this::create).isSameAs(failure);
    }

    private void create() {
        LocalDate tomorrow = NOW.toLocalDate().plusDays(1);
        salesOrderService.createSalesOrder(
                new SalesOrderCreateRequest(tomorrow, null, List.of(new SalesOrderLineRequest("OIL-FLT-001", 1, null))),
                new AuthUser("BR001", "이상철", Role.BRANCH_STAFF, "BRANCH", "WH-BR-001"));
    }

    private DataIntegrityViolationException violation(String sqlState, String constraintName) {
        SQLException sqlException = new SQLException("무결성 위반", sqlState);
        return new DataIntegrityViolationException("무결성 위반",
                new ConstraintViolationException("무결성 위반", sqlException, "insert into sales_orders", constraintName));
    }
}