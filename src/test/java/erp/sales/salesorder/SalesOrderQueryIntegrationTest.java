package erp.sales.salesorder;

import erp.sales.support.TestTokens;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class SalesOrderQueryIntegrationTest {

    static final String URL = "/api/v1/sales-orders";
    static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 9, 10, 30, 15);
    static final LocalDate TODAY = NOW.toLocalDate();

    @Autowired
    WebApplicationContext context;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    SalesOrderRepository salesOrderRepository;

    @Autowired
    EntityManager entityManager;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
        jdbcTemplate.update("delete from sales_order_lines");
        jdbcTemplate.update("delete from sales_orders");
    }

    @Test
    @DisplayName("지점 사용자는 자기 지점 요청서 상세를 볼 수 있다")
    void detail_ownBranch() throws Exception {
        save("SO-2026-0001", "WH-BR-001", SalesOrderStatus.REQUESTED, TODAY.plusDays(3), SalesOrderPriority.URGENT);

        mockMvc.perform(get(URL + "/SO-2026-0001").header(HttpHeaders.AUTHORIZATION, branch("WH-BR-001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.soNumber").value("SO-2026-0001"))
                .andExpect(jsonPath("$.data.branchCode").value("WH-BR-001"))
                .andExpect(jsonPath("$.data.urgent").value(true))
                .andExpect(jsonPath("$.data.totalQuantity").value(2))
                .andExpect(jsonPath("$.data.totalAmount").value(6400.0))
                .andExpect(jsonPath("$.data.lines.length()").value(1))
                .andExpect(jsonPath("$.data.lines[0].sku").value("OIL-FLT-001"));
    }

    @Test
    @DisplayName("지점 사용자가 다른 지점 요청서 상세를 보면 404와 SALES_ORDER_NOT_FOUND를 반환한다")
    void detail_otherBranch() throws Exception {
        save("SO-2026-0001", "WH-BR-001", SalesOrderStatus.REQUESTED, TODAY.plusDays(3), SalesOrderPriority.NORMAL);

        mockMvc.perform(get(URL + "/SO-2026-0001").header(HttpHeaders.AUTHORIZATION, branch("WH-BR-002")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_NOT_FOUND"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "HQ_MANAGER", "HQ_STAFF"})
    @DisplayName("본사 사용자는 모든 지점 요청서 상세를 볼 수 있다")
    void detail_hq(String role) throws Exception {
        save("SO-2026-0001", "WH-BR-002", SalesOrderStatus.REQUESTED, TODAY.plusDays(3), SalesOrderPriority.NORMAL);

        mockMvc.perform(get(URL + "/SO-2026-0001").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(role)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.branchCode").value("WH-BR-002"));
    }

    @Test
    @DisplayName("없는 요청 번호면 404와 SALES_ORDER_NOT_FOUND를 반환한다")
    void detail_notFound() throws Exception {
        mockMvc.perform(get(URL + "/SO-2026-9999").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_NOT_FOUND"));
    }

    @Test
    @DisplayName("지점 사용자인데 토큰에 지점 코드가 없으면 403과 FORBIDDEN을 반환한다")
    void detail_branchWithoutTenancyCode() throws Exception {
        save("SO-2026-0001", "WH-BR-001", SalesOrderStatus.REQUESTED, TODAY.plusDays(3), SalesOrderPriority.NORMAL);
        Map<String, Object> claims = TestTokens.claims("BRANCH_STAFF");
        claims.remove("tenancyCode");

        mockMvc.perform(get(URL + "/SO-2026-0001").header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token(claims)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("본사 KPI는 모든 지점의 상태별 건수와 지연 건수를 센다")
    void kpi_hq() throws Exception {
        saveKpiOrders();

        mockMvc.perform(get(URL + "/summary").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeTotal").value(6))
                .andExpect(jsonPath("$.data.requested").value(2))
                .andExpect(jsonPath("$.data.approved").value(1))
                .andExpect(jsonPath("$.data.shipped").value(2))
                .andExpect(jsonPath("$.data.delayed").value(2));
    }

    @Test
    @DisplayName("지점 KPI는 자기 지점 요청서만 센다")
    void kpi_branch() throws Exception {
        saveKpiOrders();

        mockMvc.perform(get(URL + "/summary").header(HttpHeaders.AUTHORIZATION, branch("WH-BR-001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeTotal").value(4))
                .andExpect(jsonPath("$.data.requested").value(1))
                .andExpect(jsonPath("$.data.approved").value(1))
                .andExpect(jsonPath("$.data.shipped").value(1))
                .andExpect(jsonPath("$.data.delayed").value(2));
    }

    @Test
    @DisplayName("요청서가 없으면 KPI는 모두 0이다")
    void kpi_empty() throws Exception {
        mockMvc.perform(get(URL + "/summary").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeTotal").value(0))
                .andExpect(jsonPath("$.data.delayed").value(0));
    }

    private void saveKpiOrders() {
        save("SO-2026-0001", "WH-BR-001", SalesOrderStatus.REQUESTED, TODAY.minusDays(1), SalesOrderPriority.NORMAL);
        save("SO-2026-0002", "WH-BR-001", SalesOrderStatus.APPROVED, TODAY.plusDays(3), SalesOrderPriority.NORMAL);
        save("SO-2026-0003", "WH-BR-001", SalesOrderStatus.SHIPPED, TODAY.minusDays(2), SalesOrderPriority.NORMAL);
        save("SO-2026-0004", "WH-BR-001", SalesOrderStatus.RECEIVED, TODAY.minusDays(5), SalesOrderPriority.NORMAL);
        save("SO-2026-0005", "WH-BR-001", SalesOrderStatus.REJECTED, TODAY.minusDays(1), SalesOrderPriority.NORMAL);
        save("SO-2026-0006", "WH-BR-002", SalesOrderStatus.REQUESTED, TODAY.plusDays(1), SalesOrderPriority.NORMAL);
        save("SO-2026-0007", "WH-BR-002", SalesOrderStatus.SHIPPED, TODAY, SalesOrderPriority.NORMAL);
    }

    private void save(String soNumber, String branchCode, SalesOrderStatus status, LocalDate deliveryDate,
                      SalesOrderPriority priority) {
        salesOrderRepository.saveAndFlush(SalesOrder.request(soNumber, branchCode, null, "BR001", "이상철",
                NOW.minusDays(10), deliveryDate,
                List.of(new RequestLine("OIL-FLT-001", "오일필터", "EA", new BigDecimal("3200"), 2, priority))));
        jdbcTemplate.update("update sales_orders set status = ? where so_number = ?", status.name(), soNumber);
        entityManager.clear();
    }

    private static String branch(String branchCode) {
        Map<String, Object> claims = TestTokens.claims("BRANCH_STAFF");
        claims.put("tenancyCode", branchCode);
        return "Bearer " + TestTokens.token(claims);
    }

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW.atZone(BUSINESS_ZONE).toInstant(), BUSINESS_ZONE);
        }
    }
}