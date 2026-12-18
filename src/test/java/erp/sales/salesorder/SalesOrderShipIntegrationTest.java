package erp.sales.salesorder;

import com.jayway.jsonpath.JsonPath;
import erp.sales.client.inventory.InventoryClient;
import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import erp.sales.support.TestTokens;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class SalesOrderShipIntegrationTest {

    static final String URL = "/api/v1/sales-orders";
    static final String SO_PREFIX = "SO-SHP-";
    static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 9, 10, 30, 15);
    static final LocalDate TODAY = NOW.toLocalDate();

    @Autowired
    WebApplicationContext context;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoBean
    InventoryClient inventoryClient;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .build();
        deleteFixtures();

        insertOrder("SO-SHP-0001", "APPROVED", 7L);
        insertOrder("SO-SHP-0002", "APPROVED", null);
        insertOrder("SO-SHP-0003", "REQUESTED", null);
        insertOrder("SO-SHP-0004", "APPROVING", null);
        insertOrder("SO-SHP-0005", "SHIPPED", 8L);
        insertOrder("SO-SHP-0006", "DRAFT", null);
    }

    @AfterEach
    void tearDown() {
        deleteFixtures();
    }

    @Test
    @DisplayName("본사 직원이 승인된 요청서를 출고하면 재고 예약을 확정하고 SHIPPED가 되며 출고자·시각이 남는다")
    void ship() throws Exception {
        ship("SO-SHP-0001", """
                {"version": 0, "shippedDate": "%s", "trackingNumber": " 6123-4567-8901 ", "shipMemo": "오후 자체 트럭 배송"}"""
                .formatted(TODAY.minusDays(1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SHIPPED"))
                .andExpect(jsonPath("$.data.fromWarehouseCode").value("WH-HQ-001"))
                .andExpect(jsonPath("$.data.shippedBy").value("HQ002"))
                .andExpect(jsonPath("$.data.shippedByName").value("박철수"))
                .andExpect(jsonPath("$.data.shippedAt").value(NOW.toString()))
                .andExpect(jsonPath("$.data.shippedDate").value(TODAY.minusDays(1).toString()))
                .andExpect(jsonPath("$.data.trackingNumber").value("6123-4567-8901"))
                .andExpect(jsonPath("$.data.shipMemo").value("오후 자체 트럭 배송"));

        verify(inventoryClient).confirmReservation(7L, "HQ002", "박철수");
        Map<String, Object> row = savedRow("SO-SHP-0001");
        assertThat(row).containsEntry("status", "SHIPPED").containsEntry("shipped_by", "HQ002");
        assertThat(row.get("shipped_at")).isNotNull();
        assertThat(savedShipping("SO-SHP-0001"))
                .containsEntry("shipped_date", TODAY.minusDays(1).toString())
                .containsEntry("tracking_number", "6123-4567-8901")
                .containsEntry("ship_memo", "오후 자체 트럭 배송");
    }

    @Test
    @DisplayName("송장번호·출고 메모를 비워 출고하면 null로 저장되고 상세에도 null로 담긴다")
    void ship_withoutOptionalFields() throws Exception {
        ship("SO-SHP-0001", """
                {"version": 0, "shippedDate": "%s", "trackingNumber": "  ", "shipMemo": ""}""".formatted(TODAY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.shippedDate").value(TODAY.toString()))
                .andExpect(jsonPath("$.data.trackingNumber").doesNotExist())
                .andExpect(jsonPath("$.data.shipMemo").doesNotExist());

        assertThat(savedShipping("SO-SHP-0001"))
                .containsEntry("shipped_date", TODAY.toString())
                .containsEntry("tracking_number", null)
                .containsEntry("ship_memo", null);
    }

    @Test
    @DisplayName("출고한 요청서를 새 버전으로 다시 출고하면 409이고 재고는 한 번만 확정한다")
    void ship_twice() throws Exception {
        String response = ship("SO-SHP-0001", 0)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Number latestVersion = JsonPath.read(response, "$.data.version");

        ship("SO-SHP-0001", latestVersion.longValue())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_INVALID_STATUS"));

        verify(inventoryClient).confirmReservation(7L, "HQ002", "박철수");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "HQ_MANAGER"})
    @DisplayName("관리자·본사 매니저도 승인된 요청서를 출고할 수 있고, 재고 예약을 확정해 SHIPPED가 된다")
    void ship_byAdminOrHqManager(String role) throws Exception {
        mockMvc.perform(post(URL + "/SO-SHP-0001/ship")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(role))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SHIPPED"))
                .andExpect(jsonPath("$.data.shippedBy").value("HQ002"));

        verify(inventoryClient).confirmReservation(7L, "HQ002", "박철수");
        assertThat(savedRow("SO-SHP-0001")).containsEntry("status", "SHIPPED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"BRANCH_MANAGER", "BRANCH_STAFF"})
    @DisplayName("지점 사용자는 출고할 수 없어 403이고 재고를 건드리지 않는다")
    void ship_forbidden(String role) throws Exception {
        mockMvc.perform(post(URL + "/SO-SHP-0001/ship")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(role))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(0)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));

        verifyNoInteractions(inventoryClient);
        assertThat(savedRow("SO-SHP-0001")).containsEntry("status", "APPROVED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"SO-SHP-0003", "SO-SHP-0004", "SO-SHP-0005"})
    @DisplayName("승인 대기·승인 처리 중·출고된 요청서를 출고하면 Inventory를 부르지 않고 409를 반환한다")
    void ship_invalidStatus(String soNumber) throws Exception {
        ship(soNumber, 0)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_INVALID_STATUS"));

        verifyNoInteractions(inventoryClient);
    }

    @Test
    @DisplayName("임시저장·없는 요청서를 출고하면 404를 반환한다")
    void ship_notFound() throws Exception {
        ship("SO-SHP-0006", 0)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_NOT_FOUND"));
        ship("SO-SHP-9999", 0)
                .andExpect(status().isNotFound());

        verifyNoInteractions(inventoryClient);
    }

    @Test
    @DisplayName("화면을 연 뒤 버전이 바뀌었으면 Inventory를 부르지 않고 409 동시 수정을 반환한다")
    void ship_staleVersion() throws Exception {
        ship("SO-SHP-0001", 5)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CONCURRENT_MODIFICATION"));

        verifyNoInteractions(inventoryClient);
    }

    @Test
    @DisplayName("version을 보내지 않으면 400을 반환한다")
    void ship_missingVersion() throws Exception {
        ship("SO-SHP-0001", """
                {"shippedDate": "%s"}""".formatted(TODAY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

        verifyNoInteractions(inventoryClient);
    }

    @Test
    @DisplayName("출고 일자를 보내지 않으면 400이고 재고를 건드리지 않는다")
    void ship_missingShippedDate() throws Exception {
        ship("SO-SHP-0001", """
                {"version": 0}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

        verifyNoInteractions(inventoryClient);
        assertThat(savedRow("SO-SHP-0001")).containsEntry("status", "APPROVED").containsEntry("shipped_by", null);
    }

    @Test
    @DisplayName("출고 일자가 오늘(한국 시간)보다 뒤면 400이고 출고를 시작하지 않는다")
    void ship_futureShippedDate() throws Exception {
        ship("SO-SHP-0001", """
                {"version": 0, "shippedDate": "%s"}""".formatted(TODAY.plusDays(1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

        verifyNoInteractions(inventoryClient);
        assertThat(savedRow("SO-SHP-0001")).containsEntry("status", "APPROVED").containsEntry("shipped_by", null);
        assertThat(savedVersion("SO-SHP-0001")).isZero();
    }

    @Test
    @DisplayName("출고 일자가 승인일 전이면 400이고, 승인일 당일이면 출고할 수 있다")
    void ship_beforeApprovalDate() throws Exception {
        jdbcTemplate.update("update sales_orders set approved_at = ? where so_number = ?",
                NOW.minusDays(1), "SO-SHP-0001");

        ship("SO-SHP-0001", """
                {"version": 0, "shippedDate": "%s"}""".formatted(TODAY.minusDays(2)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        verifyNoInteractions(inventoryClient);
        assertThat(savedRow("SO-SHP-0001")).containsEntry("status", "APPROVED").containsEntry("shipped_by", null);

        ship("SO-SHP-0001", """
                {"version": 0, "shippedDate": "%s"}""".formatted(TODAY.minusDays(1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SHIPPED"))
                .andExpect(jsonPath("$.data.shippedDate").value(TODAY.minusDays(1).toString()));
    }

    @Test
    @DisplayName("앞뒤 공백을 지우면 송장번호 50자, 출고 메모 500자인 값은 출고할 수 있다")
    void ship_maxLengthAfterStrip() throws Exception {
        String trackingNumber = "1".repeat(50);
        String memo = "가".repeat(500);

        ship("SO-SHP-0001", """
                {"version": 0, "shippedDate": "%s", "trackingNumber": "  %s  ", "shipMemo": " %s "}"""
                .formatted(TODAY, trackingNumber, memo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trackingNumber").value(trackingNumber))
                .andExpect(jsonPath("$.data.shipMemo").value(memo));

        assertThat(savedShipping("SO-SHP-0001"))
                .containsEntry("tracking_number", trackingNumber)
                .containsEntry("ship_memo", memo);
    }

    @Test
    @DisplayName("송장번호가 50자, 출고 메모가 500자를 넘으면 400이고 재고를 건드리지 않는다")
    void ship_tooLong() throws Exception {
        ship("SO-SHP-0001", """
                {"version": 0, "shippedDate": "%s", "trackingNumber": "%s"}""".formatted(TODAY, "1".repeat(51)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        ship("SO-SHP-0001", """
                {"version": 0, "shippedDate": "%s", "shipMemo": "%s"}""".formatted(TODAY, "가".repeat(501)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

        verifyNoInteractions(inventoryClient);
        assertThat(savedRow("SO-SHP-0001")).containsEntry("status", "APPROVED");
    }

    @Test
    @DisplayName("재고 예약 없이 승인된 요청서는 Inventory를 부르지 않고 409를 반환한다")
    void ship_withoutReservation() throws Exception {
        ship("SO-SHP-0002", 0)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_RESERVATION_INVALID"));

        verifyNoInteractions(inventoryClient);
    }

    @ParameterizedTest
    @ValueSource(strings = {"INVENTORY_SERVICE_UNAVAILABLE", "SALES_ORDER_RESERVATION_INVALID"})
    @DisplayName("예약 확정이 실패하면 그 오류를 반환하고 요청서는 APPROVED로 남는다")
    void ship_confirmFailed(String errorCode) throws Exception {
        willThrow(new BusinessException(ErrorCode.valueOf(errorCode)))
                .given(inventoryClient).confirmReservation(anyLong(), anyString(), any());

        ship("SO-SHP-0001", 0)
                .andExpect(status().is(ErrorCode.valueOf(errorCode).getStatus().value()))
                .andExpect(jsonPath("$.error.code").value(errorCode));

        assertThat(savedRow("SO-SHP-0001"))
                .containsEntry("status", "APPROVED")
                .containsEntry("shipped_by", "HQ002");
        mockMvc.perform(get(URL + "/SO-SHP-0001"))
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.shippedBy").doesNotExist());
    }

    @Test
    @DisplayName("재고 확정 응답을 받지 못해 다른 직원이 같은 화면에서 다시 출고하면, 처음 출고자로 재고 확정을 요청하고 처음 출고자·시각이 남는다")
    void ship_retryByOtherStaff_keepsFirstShipper() throws Exception {
        willThrow(new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE))
                .willDoNothing()
                .given(inventoryClient).confirmReservation(anyLong(), anyString(), any());

        ship("SO-SHP-0001", 0)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("INVENTORY_SERVICE_UNAVAILABLE"));

        mockMvc.perform(post(URL + "/SO-SHP-0001/ship")
                        .header(HttpHeaders.AUTHORIZATION, otherStaff())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SHIPPED"))
                .andExpect(jsonPath("$.data.shippedBy").value("HQ002"))
                .andExpect(jsonPath("$.data.shippedByName").value("박철수"))
                .andExpect(jsonPath("$.data.shippedAt").value(NOW.toString()));

        verify(inventoryClient, times(2)).confirmReservation(7L, "HQ002", "박철수");
        verify(inventoryClient, never()).confirmReservation(eq(7L), eq("HQ004"), any());
        verify(inventoryClient, never()).confirmReservation(anyLong(), anyString(), eq("김재고"));
    }

    @Test
    @DisplayName("재고 확정 응답을 받지 못해 다른 값으로 다시 출고해도 처음 입력한 출고 일자·송장번호·메모가 남는다")
    void ship_retryWithOtherValues_keepsFirstValues() throws Exception {
        willThrow(new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE))
                .willDoNothing()
                .given(inventoryClient).confirmReservation(anyLong(), anyString(), any());

        ship("SO-SHP-0001", """
                {"version": 0, "shippedDate": "%s", "trackingNumber": "6123-4567-8901", "shipMemo": "첫 메모"}"""
                .formatted(TODAY))
                .andExpect(status().isServiceUnavailable());
        mockMvc.perform(get(URL + "/SO-SHP-0001"))
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.shippedDate").doesNotExist())
                .andExpect(jsonPath("$.data.trackingNumber").doesNotExist());

        mockMvc.perform(post(URL + "/SO-SHP-0001/ship")
                        .header(HttpHeaders.AUTHORIZATION, otherStaff())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": 1, "shippedDate": "%s", "trackingNumber": "9999-0000-1111", "shipMemo": "다른 메모"}"""
                                .formatted(TODAY.minusDays(1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SHIPPED"))
                .andExpect(jsonPath("$.data.shippedBy").value("HQ002"))
                .andExpect(jsonPath("$.data.shippedDate").value(TODAY.toString()))
                .andExpect(jsonPath("$.data.trackingNumber").value("6123-4567-8901"))
                .andExpect(jsonPath("$.data.shipMemo").value("첫 메모"));

        assertThat(savedShipping("SO-SHP-0001"))
                .containsEntry("shipped_date", TODAY.toString())
                .containsEntry("tracking_number", "6123-4567-8901")
                .containsEntry("ship_memo", "첫 메모");
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 1})
    @DisplayName("재고 확정 응답을 받지 못한 뒤에는 처음 누른 화면의 버전이나 새로고침한 화면의 버전으로 다시 출고할 수 있다")
    void ship_retryWithIssuedVersion(long retryVersion) throws Exception {
        willThrow(new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE))
                .willDoNothing()
                .given(inventoryClient).confirmReservation(anyLong(), anyString(), any());
        ship("SO-SHP-0001", 0)
                .andExpect(status().isServiceUnavailable());
        assertThat(savedVersion("SO-SHP-0001")).isEqualTo(1L);

        ship("SO-SHP-0001", retryVersion)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SHIPPED"));

        verify(inventoryClient, times(2)).confirmReservation(7L, "HQ002", "박철수");
    }

    @ParameterizedTest
    @ValueSource(longs = {999, 2, -1})
    @DisplayName("재고 확정 응답을 받지 못한 뒤 발급된 적 없는 버전으로 다시 출고하면 Inventory를 부르지 않고 409 동시 수정을 반환한다")
    void ship_retryWithUnissuedVersion(long retryVersion) throws Exception {
        willThrow(new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE))
                .given(inventoryClient).confirmReservation(anyLong(), anyString(), any());
        ship("SO-SHP-0001", 0)
                .andExpect(status().isServiceUnavailable());

        ship("SO-SHP-0001", retryVersion)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CONCURRENT_MODIFICATION"));

        verify(inventoryClient, times(1)).confirmReservation(anyLong(), anyString(), any());
        assertThat(savedRow("SO-SHP-0001")).containsEntry("status", "APPROVED");
        assertThat(savedVersion("SO-SHP-0001")).isEqualTo(1L);
    }

    @Test
    @DisplayName("재고 확정 응답을 기다리는 사이 다른 직원이 출고를 끝내고 앞 요청에 통신 오류가 나면, 앞 요청도 503이 아니라 출고된 상세를 받는다")
    void ship_unknownResultAfterOtherStaffShipped() throws Exception {
        CountDownLatch firstCalled = new CountDownLatch(1);
        CountDownLatch secondDone = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        willAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                firstCalled.countDown();
                secondDone.await(10, TimeUnit.SECONDS);
                throw new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
            }
            return null;
        }).given(inventoryClient).confirmReservation(anyLong(), anyString(), any());

        CompletableFuture<MockHttpServletResponse> first =
                CompletableFuture.supplyAsync(() -> shipResponse(TestTokens.bearer("HQ_STAFF")));
        assertThat(firstCalled.await(10, TimeUnit.SECONDS)).isTrue();

        mockMvc.perform(post(URL + "/SO-SHP-0001/ship")
                        .header(HttpHeaders.AUTHORIZATION, otherStaff())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SHIPPED"));
        secondDone.countDown();

        MockHttpServletResponse firstResponse = first.get(10, TimeUnit.SECONDS);
        String body = firstResponse.getContentAsString(StandardCharsets.UTF_8);
        assertThat(firstResponse.getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(body, "$.data.status")).isEqualTo("SHIPPED");
        assertThat((String) JsonPath.read(body, "$.data.shippedBy")).isEqualTo("HQ002");
        verify(inventoryClient, times(2)).confirmReservation(7L, "HQ002", "박철수");
        assertThat(savedRow("SO-SHP-0001")).containsEntry("status", "SHIPPED");
    }

    private static String otherStaff() {
        Map<String, Object> claims = TestTokens.claims("HQ_STAFF");
        claims.put("sub", "HQ004");
        claims.put("name", "김재고");
        return "Bearer " + TestTokens.token(claims);
    }

    private void deleteFixtures() {
        jdbcTemplate.update("""
                delete from sales_order_lines
                where sales_order_id in (select id from sales_orders where so_number like ?)
                """, SO_PREFIX + "%");
        jdbcTemplate.update("delete from sales_orders where so_number like ?", SO_PREFIX + "%");
    }

    private ResultActions ship(String soNumber, long version) throws Exception {
        return ship(soNumber, body(version));
    }

    private ResultActions ship(String soNumber, String body) throws Exception {
        return mockMvc.perform(post(URL + "/" + soNumber + "/ship")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private static String body(long version) {
        return """
                {"version": %d, "shippedDate": "%s"}""".formatted(version, TODAY);
    }

    private Map<String, Object> savedShipping(String soNumber) {
        return jdbcTemplate.queryForMap("""
                select shipped_date::text as shipped_date, tracking_number, ship_memo
                from sales_orders where so_number = ?
                """, soNumber);
    }

    private MockHttpServletResponse shipResponse(String authorization) {
        try {
            return mockMvc.perform(post(URL + "/SO-SHP-0001/ship")
                            .header(HttpHeaders.AUTHORIZATION, authorization)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body(0)))
                    .andReturn().getResponse();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private Long savedVersion(String soNumber) {
        return jdbcTemplate.queryForObject("select version from sales_orders where so_number = ?", Long.class, soNumber);
    }

    private Map<String, Object> savedRow(String soNumber) {
        return jdbcTemplate.queryForMap("select status, shipped_by, shipped_at from sales_orders where so_number = ?",
                soNumber);
    }

    private void insertOrder(String soNumber, String status, Long reservationId) {
        jdbcTemplate.update("""
                insert into sales_orders (so_number, branch_code, status, requested_by, requested_by_name,
                                          requested_at, requested_delivery_date, priority, total_quantity, total_amount,
                                          from_warehouse_code, reservation_id)
                values (?, 'WH-BR-001', ?, 'BR001', '이상철', ?, ?, 'NORMAL', 1, 3200, 'WH-HQ-001', ?)
                """, soNumber, status, NOW, TODAY.plusDays(7), reservationId);
        jdbcTemplate.update("""
                insert into sales_order_lines (sales_order_id, line_no, sku, name_snapshot, unit_snapshot,
                                               unit_price_snapshot, quantity, priority)
                values ((select id from sales_orders where so_number = ?), 1, 'OIL-FLT-001', '오일필터', 'EA', 3200, 1, 'NORMAL')
                """, soNumber);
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