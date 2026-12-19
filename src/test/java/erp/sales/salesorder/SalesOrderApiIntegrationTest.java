package erp.sales.salesorder;

import com.jayway.jsonpath.JsonPath;
import erp.sales.support.TestTokens;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class SalesOrderApiIntegrationTest {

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

    MockMvc mockMvc;

    int year;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("BRANCH_STAFF")))
                .build();
        year = TODAY.getYear();
    }

    @Test
    @DisplayName("요청서를 작성하면 201과 Location, 요청 시점 부품명·단위·단가와 우선순위·도착 희망일을 담은 상세를 반환한다")
    void create_success() throws Exception {
        String body = mockMvc.perform(post(URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("""
                                [{"sku": "OIL-FLT-001", "quantity": 10, "priority": "URGENT"}, {"sku": "BRK-PAD-FR-001", "quantity": 2}]""")))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", matchesPattern(URL + "/SO-" + year + "-\\d{4,}")))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("REQUESTED"))
                .andExpect(jsonPath("$.data.urgent").value(true))
                .andExpect(jsonPath("$.data.branchCode").value("WH-BR-001"))
                .andExpect(jsonPath("$.data.requestedBy").value("BR001"))
                .andExpect(jsonPath("$.data.requestedByName").value("이상철"))
                .andExpect(jsonPath("$.data.requestedAt").value(NOW.toString()))
                .andExpect(jsonPath("$.data.requestedDeliveryDate").value(deliveryDate().toString()))
                .andExpect(jsonPath("$.data.totalQuantity").doesNotExist())
                .andExpect(jsonPath("$.data.totalAmount").value(109000.0))
                .andExpect(jsonPath("$.data.note").value("정비 대기 차량 2대"))
                .andExpect(jsonPath("$.data.lines.length()").value(2))
                .andExpect(jsonPath("$.data.lines[0].lineNo").value(1))
                .andExpect(jsonPath("$.data.lines[0].sku").value("OIL-FLT-001"))
                .andExpect(jsonPath("$.data.lines[0].name").value("오일필터"))
                .andExpect(jsonPath("$.data.lines[0].unit").value("EA"))
                .andExpect(jsonPath("$.data.lines[0].unitPrice").value(3200.0))
                .andExpect(jsonPath("$.data.lines[0].quantity").value(10))
                .andExpect(jsonPath("$.data.lines[0].priority").value("URGENT"))
                .andExpect(jsonPath("$.data.lines[1].lineNo").value(2))
                .andExpect(jsonPath("$.data.lines[1].name").value("브레이크 패드 (전륜)"))
                .andExpect(jsonPath("$.data.lines[1].unit").value("SET"))
                .andExpect(jsonPath("$.data.lines[1].unitPrice").value(38500.0))
                .andExpect(jsonPath("$.data.lines[1].quantity").value(2))
                .andExpect(jsonPath("$.data.lines[1].priority").value("NORMAL"))
                .andReturn().getResponse().getContentAsString();

        String soNumber = JsonPath.read(body, "$.data.soNumber");

        Map<String, Object> order = savedOrder(soNumber);
        assertThat(order)
                .containsEntry("branch_code", "WH-BR-001")
                .containsEntry("status", "REQUESTED")
                .containsEntry("requested_by", "BR001")
                .containsEntry("requested_by_name", "이상철")
                .containsEntry("note", "정비 대기 차량 2대")
                .containsEntry("priority", "URGENT");
        assertThat(order.get("total_quantity")).isNull();
        assertThat((BigDecimal) order.get("total_amount")).isEqualByComparingTo("109000");
        assertThat(((Date) order.get("requested_delivery_date")).toLocalDate()).isEqualTo(deliveryDate());
        assertThat(((Number) order.get("version")).longValue()).isZero();

        List<Map<String, Object>> lines = savedLines(soNumber);
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0))
                .containsEntry("line_no", 1)
                .containsEntry("sku", "OIL-FLT-001")
                .containsEntry("name_snapshot", "오일필터")
                .containsEntry("unit_snapshot", "EA")
                .containsEntry("quantity", 10)
                .containsEntry("priority", "URGENT");
        assertThat((BigDecimal) lines.get(0).get("unit_price_snapshot")).isEqualByComparingTo("3200");
        assertThat(lines.get(1))
                .containsEntry("line_no", 2)
                .containsEntry("sku", "BRK-PAD-FR-001")
                .containsEntry("unit_snapshot", "SET")
                .containsEntry("quantity", 2)
                .containsEntry("priority", "NORMAL");
        assertThat((BigDecimal) lines.get(1).get("unit_price_snapshot")).isEqualByComparingTo("38500");
    }

    @Test
    @DisplayName("본문에 요청 지점·요청자를 넣어 보내도 로그인 토큰 값으로 저장한다")
    void create_ignoresBranchAndRequesterInBody() throws Exception {
        mockMvc.perform(post(URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"requestedDeliveryDate": "%s", "branchCode": "WH-BR-999", "requestedBy": "BR999", "lines": [{"sku": "OIL-FLT-001", "quantity": 1}]}
                                """.formatted(deliveryDate())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.branchCode").value("WH-BR-001"))
                .andExpect(jsonPath("$.data.requestedBy").value("BR001"));
    }

    @Test
    @DisplayName("비고·우선순위 없이 작성하면 비고는 null, 우선순위는 NORMAL, 긴급 요청서가 아니다")
    void create_withoutNoteAndPriority() throws Exception {
        mockMvc.perform(post(URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"requestedDeliveryDate": "%s", "lines": [{"sku": "OIL-FLT-001", "quantity": 1}]}
                                """.formatted(deliveryDate())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.note").doesNotExist())
                .andExpect(jsonPath("$.data.urgent").value(false))
                .andExpect(jsonPath("$.data.lines[0].priority").value("NORMAL"))
                .andExpect(jsonPath("$.data.totalQuantity").value(1));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 60})
    @DisplayName("도착 희망일은 오늘부터 60일 이후까지 고를 수 있다")
    void create_deliveryDateInRange(int days) throws Exception {
        LocalDate date = TODAY.plusDays(days);

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(date.toString(), oneLine("OIL-FLT-001"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.requestedDeliveryDate").value(date.toString()));
    }

    @Test
    @DisplayName("지점 관리자도 요청서를 작성할 수 있다")
    void create_branchManager() throws Exception {
        mockMvc.perform(post(URL)
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("BRANCH_MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(oneLine("OIL-FLT-001"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("REQUESTED"));
    }

    @Test
    @DisplayName("주문을 저장한 트랜잭션이 끝나기 전에는 다른 연결이 같은 연도 번호를 발급할 수 없다")
    void numberLockIsScopedToYearAndTransaction() throws Exception {
        String body = createBody(oneLine("OIL-FLT-001"));

        String number = createAndReadSoNumber(body);
        int orderYear = Integer.parseInt(number.split("-")[1]);
        try (var connection = jdbcTemplate.getDataSource().getConnection();
             var statement = connection.prepareStatement("SELECT pg_try_advisory_xact_lock(21327, ?)")) {
            statement.setInt(1, orderYear);
            try (var sameYear = statement.executeQuery()) {
                assertThat(sameYear.next()).isTrue();
                assertThat(sameYear.getBoolean(1)).isFalse();
            }
            statement.setInt(1, orderYear + 1);
            try (var nextYear = statement.executeQuery()) {
                assertThat(nextYear.next()).isTrue();
                assertThat(nextYear.getBoolean(1)).isTrue();
            }
        }
    }

    @Test
    @DisplayName("요청 번호는 올해 마지막 번호 다음 순번이다")
    void create_nextSoNumber() throws Exception {
        String body = createBody(oneLine("OIL-FLT-001"));

        int first = soSequence(createAndReadSoNumber(body));
        int second = soSequence(createAndReadSoNumber(body));

        assertThat(second).isEqualTo(first + 1);
    }

    @Test
    @DisplayName("요청 번호 순번은 숫자로 비교해서 9999와 10000이 있으면 10001을 발급한다")
    void create_nextSoNumberComparesNumerically() throws Exception {
        String prefix = "SO-" + year + "-";
        insertOrder(prefix + "9999");
        insertOrder(prefix + "10000");

        String soNumber = createAndReadSoNumber(createBody(oneLine("OIL-FLT-001")));

        assertThat(soNumber).isEqualTo(prefix + "10001");
    }

    @Test
    @DisplayName("없는 부품이면 404와 ITEM_NOT_FOUND를 반환한다")
    void create_itemNotFound() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(oneLine("NO-SUCH-SKU"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("ITEM_NOT_FOUND"));
    }

    @Test
    @DisplayName("거래 중단 부품이면 409와 ITEM_INACTIVE를 반환한다")
    void create_itemInactive() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(oneLine("WPR-BLD-22"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("ITEM_INACTIVE"));
    }

    @Test
    @DisplayName("소수 수량이면 400을 반환하고 요청서를 저장하지 않는다")
    void create_fractionalQuantityNotSaved() throws Exception {
        long before = countOrders();

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("""
                                [{"sku": "OIL-FLT-001", "quantity": 1.9}]""")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

        assertThat(countOrders()).isEqualTo(before);
    }

    @Test
    @DisplayName("Item 단가의 소수 자릿수를 반올림하지 않고 그대로 저장한다")
    void unitPriceSnapshotKeepsScale() {
        SalesOrder order = SalesOrder.request("SO-TEST-0001", "WH-BR-001", null, "BR001", "이상철",
                NOW, TODAY,
                List.of(new RequestLine("PAD+A", "브레이크 패드", "SET", new BigDecimal("12.345"), 1, null)));

        salesOrderRepository.saveAndFlush(order);

        assertThat(savedLines("SO-TEST-0001").get(0).get("unit_price_snapshot")).isEqualTo(new BigDecimal("12.345"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"HQ_MANAGER", "HQ_STAFF", "ADMIN"})
    @DisplayName("본사 사용자는 요청서를 작성할 수 없어 403과 FORBIDDEN을 반환한다")
    void create_forbiddenForHq(String role) throws Exception {
        mockMvc.perform(post(URL)
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(role))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(oneLine("OIL-FLT-001"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidCreateRequests")
    @DisplayName("잘못된 작성 요청이면 400과 INVALID_REQUEST를 반환한다")
    void create_invalidRequest(String description, String body) throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    static Stream<Arguments> invalidCreateRequests() {
        String tooManyLines = IntStream.rangeClosed(1, 101)
                .mapToObj(i -> """
                        {"sku": "OIL-FLT-001", "quantity": 1}""")
                .collect(Collectors.joining(", ", "[", "]"));
        return Stream.of(
                Arguments.of("품목 목록 없음", """
                        {"requestedDeliveryDate": "%s", "note": "정비 대기 차량 2대"}
                        """.formatted(deliveryDate())),
                Arguments.of("품목 없음", createBody("[]")),
                Arguments.of("품목 101개", createBody(tooManyLines)),
                Arguments.of("품목에 null", createBody("[null]")),
                Arguments.of("수량 0", createBody("""
                        [{"sku": "OIL-FLT-001", "quantity": 0}]""")),
                Arguments.of("수량 음수", createBody("""
                        [{"sku": "OIL-FLT-001", "quantity": -1}]""")),
                Arguments.of("수량 소수", createBody("""
                        [{"sku": "OIL-FLT-001", "quantity": 1.9}]""")),
                Arguments.of("수량 없음", createBody("""
                        [{"sku": "OIL-FLT-001"}]""")),
                Arguments.of("SKU 공백", createBody("""
                        [{"sku": " ", "quantity": 1}]""")),
                Arguments.of("SKU 81자", createBody("""
                        [{"sku": "%s", "quantity": 1}]""".formatted("A".repeat(81)))),
                Arguments.of("SKU에 쉼표", createBody("""
                        [{"sku": "OIL-FLT-001,AIR-FLT-002", "quantity": 1}]""")),
                Arguments.of("같은 SKU 두 줄", createBody("""
                        [{"sku": "OIL-FLT-001", "quantity": 1}, {"sku": "OIL-FLT-001", "quantity": 2}]""")),
                Arguments.of("없는 SKU 두 줄", createBody("""
                        [{"sku": "NO-SUCH-SKU", "quantity": 1}, {"sku": "NO-SUCH-SKU", "quantity": 2}]""")),
                Arguments.of("거래 중단 SKU 두 줄", createBody("""
                        [{"sku": "WPR-BLD-22", "quantity": 1}, {"sku": "WPR-BLD-22", "quantity": 2}]""")),
                Arguments.of("우선순위 잘못된 값", createBody("""
                        [{"sku": "OIL-FLT-001", "quantity": 1, "priority": "HIGH"}]""")),
                Arguments.of("도착 희망일 없음", """
                        {"lines": [{"sku": "OIL-FLT-001", "quantity": 1}]}
                        """),
                Arguments.of("도착 희망일 어제", createBody(TODAY.minusDays(1).toString(), oneLine("OIL-FLT-001"))),
                Arguments.of("도착 희망일 61일 후", createBody(TODAY.plusDays(61).toString(), oneLine("OIL-FLT-001"))),
                Arguments.of("도착 희망일 형식 오류", createBody("2026-13-01", oneLine("OIL-FLT-001"))),
                Arguments.of("도착 희망일 어제 + 없는 SKU", createBody(TODAY.minusDays(1).toString(), oneLine("NO-SUCH-SKU"))),
                Arguments.of("비고 501자", """
                        {"requestedDeliveryDate": "%s", "note": "%s", "lines": [{"sku": "OIL-FLT-001", "quantity": 1}]}
                        """.formatted(deliveryDate(), "가".repeat(501)))
        );
    }

    private Map<String, Object> savedOrder(String soNumber) {
        return jdbcTemplate.queryForMap("""
                select branch_code, status, requested_by, requested_by_name, requested_delivery_date, note, version,
                       priority, total_quantity, total_amount
                from sales_orders where so_number = ?
                """, soNumber);
    }

    private List<Map<String, Object>> savedLines(String soNumber) {
        return jdbcTemplate.queryForList("""
                select line_no, sku, name_snapshot, unit_snapshot, unit_price_snapshot, quantity, priority
                from sales_order_lines
                where sales_order_id = (select id from sales_orders where so_number = ?)
                order by line_no
                """, soNumber);
    }

    private long countOrders() {
        return jdbcTemplate.queryForObject("select count(*) from sales_orders", Long.class);
    }

    private void insertOrder(String soNumber) {
        jdbcTemplate.update("""
                insert into sales_orders (so_number, branch_code, status, requested_by, requested_by_name,
                                          requested_at, requested_delivery_date, priority, total_quantity, total_amount)
                values (?, 'WH-BR-001', 'REQUESTED', 'BR001', '이상철', ?, ?, 'NORMAL', 1, 3200)
                """, soNumber, NOW, deliveryDate());
    }

    private static LocalDate deliveryDate() {
        return TODAY.plusDays(7);
    }

    private static String createBody(String lines) {
        return createBody(deliveryDate().toString(), lines);
    }

    private static String createBody(String requestedDeliveryDate, String lines) {
        return """
                {"requestedDeliveryDate": "%s", "note": "정비 대기 차량 2대", "lines": %s}
                """.formatted(requestedDeliveryDate, lines);
    }

    private static String oneLine(String sku) {
        return """
                [{"sku": "%s", "quantity": 1}]""".formatted(sku);
    }

    private String createAndReadSoNumber(String body) throws Exception {
        String response = mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.soNumber");
    }

    private int soSequence(String soNumber) {
        return Integer.parseInt(soNumber.substring(soNumber.lastIndexOf('-') + 1));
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