package erp.sales.salesorder;

import erp.sales.support.TestTokens;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

    @Test
    @DisplayName("KPI도 기간을 생략하면 최근 90일 요청서만 세고, 기간을 보내면 그 기간으로 센다")
    void kpi_period() throws Exception {
        LocalDateTime old = TODAY.minusDays(100).atTime(9, 0);
        saveOrder("SO-2026-0001", "WH-BR-001", SalesOrderStatus.REQUESTED, old, old.toLocalDate().plusDays(1),
                line("OIL-FLT-001", "오일필터", 1, null));

        mockMvc.perform(get(URL + "/summary").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeTotal").value(0))
                .andExpect(jsonPath("$.data.requested").value(0))
                .andExpect(jsonPath("$.data.delayed").value(0));

        mockMvc.perform(get(URL + "/summary")
                        .param("from", old.toLocalDate().toString()).param("to", TODAY.toString())
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeTotal").value(1))
                .andExpect(jsonPath("$.data.requested").value(1))
                .andExpect(jsonPath("$.data.delayed").value(1));
    }

    @Test
    @DisplayName("KPI 숫자는 같은 기간의 기본 목록·지연 목록 건수와 같다")
    void kpi_matchesList() throws Exception {
        saveKpiOrders();
        LocalDateTime old = TODAY.minusDays(100).atTime(9, 0);
        saveOrder("SO-2026-0008", "WH-BR-001", SalesOrderStatus.REQUESTED, old, old.toLocalDate().plusDays(1),
                line("OIL-FLT-001", "오일필터", 1, null));

        mockMvc.perform(get(URL + "/summary").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(jsonPath("$.data.activeTotal").value(6))
                .andExpect(jsonPath("$.data.delayed").value(2));
        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(jsonPath("$.data.totalElements").value(6));
        mockMvc.perform(get(URL).param("delayed", "true").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(jsonPath("$.data.totalElements").value(2));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "from=2026-12-01",
            "from=2026-12-09&to=2026-12-01",
            "from=2025-12-09&to=2026-12-09"
    })
    @DisplayName("KPI 기간이 잘못되면 400과 INVALID_REQUEST를 반환한다")
    void kpi_invalidPeriod(String query) throws Exception {
        mockMvc.perform(get(URL + "/summary?" + query).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("지점 사용자는 목록에서 자기 지점 요청서만 본다 (다른 지점 코드를 보내도 무시)")
    void list_branchSeesOwnOnly() throws Exception {
        save("SO-2026-0001", "WH-BR-001", SalesOrderStatus.REQUESTED, TODAY.plusDays(3), SalesOrderPriority.NORMAL);
        save("SO-2026-0002", "WH-BR-002", SalesOrderStatus.REQUESTED, TODAY.plusDays(3), SalesOrderPriority.NORMAL);

        mockMvc.perform(get(URL).param("branchCode", "WH-BR-002")
                        .header(HttpHeaders.AUTHORIZATION, branch("WH-BR-001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].soNumber").value("SO-2026-0001"));
    }

    @Test
    @DisplayName("본사 사용자는 지점 코드로 목록을 거를 수 있다")
    void list_hqFilterByBranch() throws Exception {
        save("SO-2026-0001", "WH-BR-001", SalesOrderStatus.REQUESTED, TODAY.plusDays(3), SalesOrderPriority.NORMAL);
        save("SO-2026-0002", "WH-BR-002", SalesOrderStatus.REQUESTED, TODAY.plusDays(3), SalesOrderPriority.NORMAL);

        mockMvc.perform(get(URL).param("branchCode", "WH-BR-002")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_MANAGER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].soNumber").value("SO-2026-0002"));
    }

    @Test
    @DisplayName("기본 정렬은 요청일 최신순이고, 목록 한 줄에 긴급·지연·품목 수·합계를 담는다")
    void list_defaultSortAndFields() throws Exception {
        saveOrder("SO-2026-0001", "WH-BR-001", SalesOrderStatus.REQUESTED, NOW.minusDays(3), TODAY.minusDays(1),
                line("OIL-FLT-001", "오일필터", 2, SalesOrderPriority.URGENT),
                line("BRK-PAD-FR-001", "브레이크 패드 (전륜)", 1, null));
        saveOrder("SO-2026-0002", "WH-BR-001", SalesOrderStatus.REQUESTED, NOW.minusDays(1), TODAY.plusDays(5),
                line("OIL-FLT-001", "오일필터", 1, null));
        saveOrder("SO-2026-0003", "WH-BR-002", SalesOrderStatus.REQUESTED, NOW.minusDays(2), TODAY.plusDays(5),
                line("OIL-FLT-001", "오일필터", 1, null));

        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.content[0].soNumber").value("SO-2026-0002"))
                .andExpect(jsonPath("$.data.content[1].soNumber").value("SO-2026-0003"))
                .andExpect(jsonPath("$.data.content[2].soNumber").value("SO-2026-0001"))
                .andExpect(jsonPath("$.data.content[0].urgent").value(false))
                .andExpect(jsonPath("$.data.content[0].delayed").value(false))
                .andExpect(jsonPath("$.data.content[2].urgent").value(true))
                .andExpect(jsonPath("$.data.content[2].delayed").value(true))
                .andExpect(jsonPath("$.data.content[2].lineCount").value(2))
                .andExpect(jsonPath("$.data.content[2].totalQuantity").value(3))
                .andExpect(jsonPath("$.data.content[2].totalAmount").value(9600.0))
                .andExpect(jsonPath("$.data.content[2].requestedDeliveryDate").value(TODAY.minusDays(1).toString()));
    }

    @Test
    @DisplayName("상태를 여러 개 보내면 그중 하나인 요청서만 조회하고, 요청일이 같으면 나중에 등록한 순서")
    void list_statuses() throws Exception {
        save("SO-2026-0001", "WH-BR-001", SalesOrderStatus.REQUESTED, TODAY.plusDays(3), SalesOrderPriority.NORMAL);
        save("SO-2026-0002", "WH-BR-001", SalesOrderStatus.APPROVED, TODAY.plusDays(3), SalesOrderPriority.NORMAL);
        save("SO-2026-0003", "WH-BR-001", SalesOrderStatus.SHIPPED, TODAY.plusDays(3), SalesOrderPriority.NORMAL);
        save("SO-2026-0004", "WH-BR-001", SalesOrderStatus.REJECTED, TODAY.plusDays(3), SalesOrderPriority.NORMAL);

        mockMvc.perform(get(URL).param("status", "REQUESTED", "SHIPPED")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.content[0].soNumber").value("SO-2026-0003"))
                .andExpect(jsonPath("$.data.content[1].soNumber").value("SO-2026-0001"));
    }

    @Test
    @DisplayName("상태를 고르지 않으면 거절 건을 빼고 조회한다")
    void list_defaultExcludesRejected() throws Exception {
        saveKpiOrders();

        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(6));
    }

    @Test
    @DisplayName("거절 상태를 직접 고르면 거절 건을 조회한다")
    void list_rejectedWhenSelected() throws Exception {
        saveKpiOrders();

        mockMvc.perform(get(URL).param("status", "REJECTED")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].soNumber").value("SO-2026-0005"));
    }

    @Test
    @DisplayName("status를 빈 값으로 보내면 고르지 않은 것과 같다")
    void list_emptyStatus() throws Exception {
        saveKpiOrders();

        mockMvc.perform(get(URL + "?status=").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(6));
    }

    @Test
    @DisplayName("상태를 고르지 않으면 임시저장·취소 건도 빼고 조회한다")
    void list_defaultExcludesDraftAndCancelled() throws Exception {
        saveKpiOrders();
        saveDraftAndCancelled();

        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, branch("WH-BR-001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(4));
    }

    @Test
    @DisplayName("지점 사용자는 status=DRAFT로 자기 지점 임시저장 요청서를 조회한다")
    void list_branchDraftWhenSelected() throws Exception {
        saveKpiOrders();
        saveDraftAndCancelled();

        mockMvc.perform(get(URL).param("status", "DRAFT").header(HttpHeaders.AUTHORIZATION, branch("WH-BR-001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].soNumber").value("SO-2026-0008"));
    }

    @Test
    @DisplayName("목록 응답에 상태만 뺀 같은 조건의 상태 탭 건수가 담긴다")
    void list_statusCounts() throws Exception {
        saveKpiOrders();
        saveDraftAndCancelled();

        mockMvc.perform(get(URL).param("status", "SHIPPED").header(HttpHeaders.AUTHORIZATION, branch("WH-BR-001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.statusCounts.all").value(4))
                .andExpect(jsonPath("$.data.statusCounts.draft").value(1))
                .andExpect(jsonPath("$.data.statusCounts.requested").value(1))
                .andExpect(jsonPath("$.data.statusCounts.approved").value(1))
                .andExpect(jsonPath("$.data.statusCounts.rejected").value(1))
                .andExpect(jsonPath("$.data.statusCounts.shipped").value(1))
                .andExpect(jsonPath("$.data.statusCounts.received").value(1))
                .andExpect(jsonPath("$.data.statusCounts.cancelled").value(1));
    }

    @Test
    @DisplayName("본사는 임시저장 요청서를 목록·탭 건수에서 볼 수 없고, status=DRAFT로 골라도 나오지 않는다")
    void list_hqExcludesDraft() throws Exception {
        saveKpiOrders();
        saveDraftAndCancelled();

        mockMvc.perform(get(URL).param("status", "DRAFT").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0))
                .andExpect(jsonPath("$.data.statusCounts.draft").value(0))
                .andExpect(jsonPath("$.data.statusCounts.all").value(6))
                .andExpect(jsonPath("$.data.statusCounts.cancelled").value(1));
    }

    @Test
    @DisplayName("KPI 전체는 임시저장·거절·취소를 빼고 센다")
    void kpi_excludesDraftAndCancelled() throws Exception {
        saveKpiOrders();
        saveDraftAndCancelled();

        mockMvc.perform(get(URL + "/summary").header(HttpHeaders.AUTHORIZATION, branch("WH-BR-001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeTotal").value(4))
                .andExpect(jsonPath("$.data.requested").value(1));
    }

    @Test
    @DisplayName("승인 처리 중 요청서는 기본 목록·전체 탭·지연·KPI 전체에 포함되고 승인 처리 중 탭에 따로 센다")
    void list_approving() throws Exception {
        save("SO-2026-0010", "WH-BR-001", SalesOrderStatus.APPROVING, TODAY.minusDays(1), SalesOrderPriority.NORMAL);
        String hqStaff = TestTokens.bearer("HQ_STAFF");

        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, hqStaff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].status").value("APPROVING"))
                .andExpect(jsonPath("$.data.content[0].delayed").value(true))
                .andExpect(jsonPath("$.data.statusCounts.all").value(1))
                .andExpect(jsonPath("$.data.statusCounts.approving").value(1))
                .andExpect(jsonPath("$.data.statusCounts.requested").value(0));
        mockMvc.perform(get(URL).param("delayed", "true").header(HttpHeaders.AUTHORIZATION, hqStaff))
                .andExpect(jsonPath("$.data.totalElements").value(1));
        mockMvc.perform(get(URL + "/summary").header(HttpHeaders.AUTHORIZATION, hqStaff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeTotal").value(1))
                .andExpect(jsonPath("$.data.requested").value(0))
                .andExpect(jsonPath("$.data.delayed").value(1));
    }

    @Test
    @DisplayName("delayed=true면 지연 요청서만 조회한다")
    void list_delayed() throws Exception {
        saveKpiOrders();

        mockMvc.perform(get(URL).param("delayed", "true")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.content[0].soNumber").value("SO-2026-0003"))
                .andExpect(jsonPath("$.data.content[1].soNumber").value("SO-2026-0001"));
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
            "0001, SO-2026-0001",
            "br-002, SO-2026-0002",
            "pad-fr, SO-2026-0002",
            "브레이크, SO-2026-0002"
    })
    @DisplayName("검색어는 요청 번호·지점 코드·SKU·부품명 일부로 대소문자 없이 찾는다")
    void list_keyword(String keyword, String expected) throws Exception {
        saveKeywordOrders();

        mockMvc.perform(get(URL).param("keyword", keyword)
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].soNumber").value(expected));
    }

    @ParameterizedTest
    @ValueSource(strings = {"%", "_"})
    @DisplayName("검색어의 %, _는 글자 그대로 찾는다")
    void list_keywordEscapesWildcard(String keyword) throws Exception {
        saveKeywordOrders();

        mockMvc.perform(get(URL).param("keyword", keyword)
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    @DisplayName("기간을 생략하면 최근 90일(오늘 포함) 요청서만 조회한다")
    void list_defaultPeriod() throws Exception {
        LocalDateTime firstDay = TODAY.minusDays(89).atStartOfDay();
        LocalDateTime dayBefore = TODAY.minusDays(90).atTime(23, 59, 59);
        saveOrder("SO-2026-0001", "WH-BR-001", SalesOrderStatus.REQUESTED, firstDay,
                firstDay.toLocalDate().plusDays(1), line("OIL-FLT-001", "오일필터", 1, null));
        saveOrder("SO-2026-0002", "WH-BR-001", SalesOrderStatus.REQUESTED, dayBefore,
                dayBefore.toLocalDate().plusDays(1), line("OIL-FLT-001", "오일필터", 1, null));

        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].soNumber").value("SO-2026-0001"));
    }

    @Test
    @DisplayName("기간을 보내면 끝 날짜의 하루 전체를 포함한다")
    void list_periodIncludesEndDate() throws Exception {
        LocalDateTime lateNight = TODAY.minusDays(100).atTime(23, 59, 59);
        saveOrder("SO-2026-0001", "WH-BR-001", SalesOrderStatus.REQUESTED, lateNight,
                lateNight.toLocalDate().plusDays(1), line("OIL-FLT-001", "오일필터", 1, null));
        String day = lateNight.toLocalDate().toString();

        mockMvc.perform(get(URL).param("from", day).param("to", day)
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1));
    }

    @Test
    @DisplayName("총 금액 오름차순으로 정렬할 수 있다")
    void list_sortByTotalAmount() throws Exception {
        saveOrder("SO-2026-0001", "WH-BR-001", SalesOrderStatus.REQUESTED, NOW.minusDays(1), TODAY.plusDays(3),
                line("OIL-FLT-001", "오일필터", 3, null));
        saveOrder("SO-2026-0002", "WH-BR-001", SalesOrderStatus.REQUESTED, NOW.minusDays(1), TODAY.plusDays(3),
                line("OIL-FLT-001", "오일필터", 1, null));
        saveOrder("SO-2026-0003", "WH-BR-001", SalesOrderStatus.REQUESTED, NOW.minusDays(1), TODAY.plusDays(3),
                line("OIL-FLT-001", "오일필터", 2, null));

        mockMvc.perform(get(URL).param("sort", "totalAmount,asc")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].soNumber").value("SO-2026-0002"))
                .andExpect(jsonPath("$.data.content[1].soNumber").value("SO-2026-0003"))
                .andExpect(jsonPath("$.data.content[2].soNumber").value("SO-2026-0001"));
    }

    @ParameterizedTest(name = "총 수량 {0}")
    @CsvSource({
            "asc, SO-2026-0003, SO-2026-0002",
            "desc, SO-2026-0002, SO-2026-0003"
    })
    @DisplayName("단위가 섞인 요청서는 총 수량이 비어 있고, 총 수량 정렬에서 방향과 상관없이 맨 뒤다")
    void list_mixedUnitsTotalQuantity(String direction, String first, String second) throws Exception {
        saveOrder("SO-2026-0001", "WH-BR-001", SalesOrderStatus.REQUESTED, NOW.minusDays(1), TODAY.plusDays(3),
                line("OIL-FLT-001", "오일필터", "EA", 10), line("BRK-PAD-FR-001", "브레이크 패드 (전륜)", "SET", 5));
        saveOrder("SO-2026-0002", "WH-BR-001", SalesOrderStatus.REQUESTED, NOW.minusDays(1), TODAY.plusDays(3),
                line("OIL-FLT-001", "오일필터", "EA", 3));
        saveOrder("SO-2026-0003", "WH-BR-001", SalesOrderStatus.REQUESTED, NOW.minusDays(1), TODAY.plusDays(3),
                line("OIL-FLT-001", "오일필터", "EA", 1));

        mockMvc.perform(get(URL).param("sort", "totalQuantity," + direction)
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].soNumber").value(first))
                .andExpect(jsonPath("$.data.content[1].soNumber").value(second))
                .andExpect(jsonPath("$.data.content[2].soNumber").value("SO-2026-0001"))
                .andExpect(jsonPath("$.data.content[2].totalQuantity").doesNotExist())
                .andExpect(jsonPath("$.data.content[2].totalAmount").value(48000.0));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "size=10",
            "size=50",
            "from=2025-12-10&to=2026-12-09",
            "status=REQUESTED,APPROVED,SHIPPED",
            "sort=requestedDeliveryDate,asc"
    })
    @DisplayName("허용하는 목록 조건이면 200을 반환한다")
    void list_validParams(String query) throws Exception {
        mockMvc.perform(get(URL + "?" + query).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "from=2026-12-01",
            "to=2026-12-01",
            "from=2026-12-09&to=2026-12-01",
            "from=2025-12-09&to=2026-12-09",
            "from=2026-13-01&to=2026-12-09",
            "size=30",
            "sort=note,asc",
            "status=CANCELED",
            "delayed=abc"
    })
    @DisplayName("잘못된 목록 조건이면 400과 INVALID_REQUEST를 반환한다")
    void list_invalidParams(String query) throws Exception {
        mockMvc.perform(get(URL + "?" + query).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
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

    private void saveDraftAndCancelled() {
        save("SO-2026-0008", "WH-BR-001", SalesOrderStatus.DRAFT, TODAY.plusDays(5), SalesOrderPriority.NORMAL);
        save("SO-2026-0009", "WH-BR-001", SalesOrderStatus.CANCELLED, TODAY.plusDays(5), SalesOrderPriority.NORMAL);
    }

    private void saveKeywordOrders() {
        saveOrder("SO-2026-0001", "WH-BR-001", SalesOrderStatus.REQUESTED, NOW.minusDays(1), TODAY.plusDays(3),
                line("OIL-FLT-001", "오일필터", 1, null));
        saveOrder("SO-2026-0002", "WH-BR-002", SalesOrderStatus.REQUESTED, NOW.minusDays(1), TODAY.plusDays(3),
                line("BRK-PAD-FR-001", "브레이크 패드 (전륜)", 1, null));
    }

    private void save(String soNumber, String branchCode, SalesOrderStatus status, LocalDate deliveryDate,
                      SalesOrderPriority priority) {
        saveOrder(soNumber, branchCode, status, NOW.minusDays(10), deliveryDate,
                line("OIL-FLT-001", "오일필터", 2, priority));
    }

    private void saveOrder(String soNumber, String branchCode, SalesOrderStatus status, LocalDateTime requestedAt,
                           LocalDate deliveryDate, RequestLine... lines) {
        salesOrderRepository.saveAndFlush(SalesOrder.request(soNumber, branchCode, null, "BR001", "이상철",
                requestedAt, deliveryDate, List.of(lines)));
        jdbcTemplate.update("update sales_orders set status = ? where so_number = ?", status.name(), soNumber);
        entityManager.clear();
    }

    private static RequestLine line(String sku, String name, int quantity, SalesOrderPriority priority) {
        return new RequestLine(sku, name, "EA", new BigDecimal("3200"), quantity, priority);
    }

    private static RequestLine line(String sku, String name, String unit, int quantity) {
        return new RequestLine(sku, name, unit, new BigDecimal("3200"), quantity, null);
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