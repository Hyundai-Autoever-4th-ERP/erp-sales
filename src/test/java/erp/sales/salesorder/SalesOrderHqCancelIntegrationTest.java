package erp.sales.salesorder;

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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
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
class SalesOrderHqCancelIntegrationTest {

    static final String URL = "/api/v1/sales-orders";
    static final String SO_PREFIX = "SO-HCN-";
    static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 10, 9, 30, 15);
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
                .defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_MANAGER")))
                .build();
        deleteFixtures();

        insertOrder("SO-HCN-0001", "APPROVED", 7L);
        insertOrder("SO-HCN-0002", "APPROVED", null);
        insertOrder("SO-HCN-0003", "REQUESTED", null);
        insertOrder("SO-HCN-0004", "SHIPPED", 8L);
        insertOrder("SO-HCN-0005", "CANCELLED", null);
        insertOrder("SO-HCN-0006", "DRAFT", null);
        insertOrder("SO-HCN-0007", "APPROVED", 9L);
        jdbcTemplate.update("""
                update sales_orders set shipped_by = 'HQ003', shipped_by_name = '최민수', shipped_at = ?
                where so_number = 'SO-HCN-0007'
                """, NOW.minusMinutes(10));
    }

    @AfterEach
    void tearDown() {
        deleteFixtures();
    }

    @Test
    @DisplayName("본사 매니저가 승인된 요청서를 취소하면 재고 예약을 해제하고 CANCELLED가 되며 본사 취소로 남는다")
    void hqCancel() throws Exception {
        hqCancel("SO-HCN-0001", 0, "지점 요청으로 출고 전 취소")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelledBy").value("HQ002"))
                .andExpect(jsonPath("$.data.cancelledByName").value("박철수"))
                .andExpect(jsonPath("$.data.cancelledAt").value(NOW.toString()))
                .andExpect(jsonPath("$.data.cancelReason").value("지점 요청으로 출고 전 취소"))
                .andExpect(jsonPath("$.data.cancelledBySide").value("HQ"))
                .andExpect(jsonPath("$.data.hqCancelStarted").value(true));

        verify(inventoryClient).cancelReservation(7L);
        assertThat(savedRow("SO-HCN-0001"))
                .containsEntry("status", "CANCELLED")
                .containsEntry("cancelled_by", "HQ002")
                .containsEntry("cancel_reason", "지점 요청으로 출고 전 취소")
                .containsEntry("cancelled_by_side", "HQ");
    }

    @Test
    @DisplayName("관리자도 승인된 요청서를 본사 취소할 수 있다")
    void hqCancel_byAdmin() throws Exception {
        mockMvc.perform(post(URL + "/SO-HCN-0001/hq-cancel")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(0, "취소")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelledBySide").value("HQ"));

        verify(inventoryClient).cancelReservation(7L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"HQ_STAFF", "BRANCH_MANAGER", "BRANCH_STAFF"})
    @DisplayName("본사 직원·지점 사용자는 본사 취소를 할 수 없어 403이고 재고를 건드리지 않는다")
    void hqCancel_forbidden(String role) throws Exception {
        mockMvc.perform(post(URL + "/SO-HCN-0001/hq-cancel")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(role))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(0, "취소")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));

        verifyNoInteractions(inventoryClient);
        assertThat(savedRow("SO-HCN-0001")).containsEntry("status", "APPROVED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"SO-HCN-0003", "SO-HCN-0004", "SO-HCN-0005"})
    @DisplayName("승인 대기·출고·취소된 요청서를 본사 취소하면 Inventory를 부르지 않고 409를 반환한다")
    void hqCancel_invalidStatus(String soNumber) throws Exception {
        hqCancel(soNumber, 0, "취소")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_INVALID_STATUS"));

        verifyNoInteractions(inventoryClient);
    }

    @Test
    @DisplayName("임시저장·없는 요청서를 본사 취소하면 404를 반환한다")
    void hqCancel_notFound() throws Exception {
        hqCancel("SO-HCN-0006", 0, "취소")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_NOT_FOUND"));
        hqCancel("SO-HCN-9999", 0, "취소")
                .andExpect(status().isNotFound());

        verifyNoInteractions(inventoryClient);
    }

    @Test
    @DisplayName("화면을 연 뒤 버전이 바뀌었으면 Inventory를 부르지 않고 409 동시 수정을 반환한다")
    void hqCancel_staleVersion() throws Exception {
        hqCancel("SO-HCN-0001", 5, "취소")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CONCURRENT_MODIFICATION"));

        verifyNoInteractions(inventoryClient);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"version\": 0}", "{\"version\": 0, \"reason\": \"  \"}", "{\"reason\": \"취소\"}"})
    @DisplayName("사유가 없거나 비어 있거나 version이 없으면 400이고 재고를 건드리지 않는다")
    void hqCancel_invalidRequest(String content) throws Exception {
        hqCancelWith("SO-HCN-0001", content)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

        verifyNoInteractions(inventoryClient);
    }

    @Test
    @DisplayName("사유가 200자를 넘으면 400이다")
    void hqCancel_reasonTooLong() throws Exception {
        hqCancel("SO-HCN-0001", 0, "가".repeat(201))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

        verifyNoInteractions(inventoryClient);
    }

    @Test
    @DisplayName("출고를 시작한 요청서는 Inventory를 부르지 않고 409를 반환한다")
    void hqCancel_shippingStarted() throws Exception {
        hqCancel("SO-HCN-0007", 0, "취소")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_INVALID_STATUS"));

        verifyNoInteractions(inventoryClient);
        assertThat(savedRow("SO-HCN-0007"))
                .containsEntry("status", "APPROVED")
                .containsEntry("cancelled_by", null);
    }

    @Test
    @DisplayName("재고 예약 없이 승인된 요청서는 Inventory를 부르지 않고 바로 취소한다")
    void hqCancel_withoutReservation() throws Exception {
        hqCancel("SO-HCN-0002", 0, "취소")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelledBySide").value("HQ"));

        verifyNoInteractions(inventoryClient);
    }

    @Test
    @DisplayName("Inventory에 예약이 없으면(404) 풀 재고가 없으므로 해제 없이 CANCELLED가 되고, 그 뒤에는 출고할 수 없다")
    void hqCancel_reservationNotFound() throws Exception {
        willThrow(new BusinessException(ErrorCode.SALES_ORDER_RESERVATION_INVALID))
                .given(inventoryClient).cancelReservation(anyLong());

        hqCancel("SO-HCN-0001", 0, "취소")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelledBy").value("HQ002"))
                .andExpect(jsonPath("$.data.cancelledBySide").value("HQ"));

        verify(inventoryClient).cancelReservation(7L);
        assertThat(savedRow("SO-HCN-0001"))
                .containsEntry("status", "CANCELLED")
                .containsEntry("cancelled_by_side", "HQ");
        ship("SO-HCN-0001", savedVersion("SO-HCN-0001"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_INVALID_STATUS"));
        verify(inventoryClient, never()).confirmReservation(anyLong(), anyString(), any());
    }

    @Test
    @DisplayName("예약이 이미 확정됐으면(409) 그 오류를 반환하고 취소 시작 기록을 지워 다시 출고할 수 있다")
    void hqCancel_reservationConfirmed() throws Exception {
        willThrow(new BusinessException(ErrorCode.SALES_ORDER_INVALID_STATUS))
                .given(inventoryClient).cancelReservation(anyLong());

        hqCancel("SO-HCN-0001", 0, "취소")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_INVALID_STATUS"));

        assertThat(savedRow("SO-HCN-0001"))
                .containsEntry("status", "APPROVED")
                .containsEntry("cancelled_by", null)
                .containsEntry("cancel_reason", null)
                .containsEntry("cancelled_by_side", null);
        mockMvc.perform(get(URL + "/SO-HCN-0001"))
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.hqCancelStarted").value(false));
        ship("SO-HCN-0001", savedVersion("SO-HCN-0001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SHIPPED"));
    }

    @Test
    @DisplayName("재고 해제 응답을 받지 못해 다른 직원이 다시 취소하면, 처음 취소자·사유로 끝나고 예약 해제를 다시 요청한다")
    void hqCancel_retryByOtherManager_keepsFirstCanceller() throws Exception {
        willThrow(new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE))
                .willDoNothing()
                .given(inventoryClient).cancelReservation(anyLong());

        hqCancel("SO-HCN-0001", 0, "첫 사유")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("INVENTORY_SERVICE_UNAVAILABLE"));
        mockMvc.perform(get(URL + "/SO-HCN-0001"))
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.hqCancelStarted").value(true))
                .andExpect(jsonPath("$.data.cancelledBy").doesNotExist())
                .andExpect(jsonPath("$.data.cancelReason").doesNotExist())
                .andExpect(jsonPath("$.data.cancelledBySide").doesNotExist());

        mockMvc.perform(post(URL + "/SO-HCN-0001/hq-cancel")
                        .header(HttpHeaders.AUTHORIZATION, otherManager())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(1, "다른 사유")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelledBy").value("HQ002"))
                .andExpect(jsonPath("$.data.cancelledByName").value("박철수"))
                .andExpect(jsonPath("$.data.cancelledAt").value(NOW.toString()))
                .andExpect(jsonPath("$.data.cancelReason").value("첫 사유"));

        verify(inventoryClient, times(2)).cancelReservation(7L);
    }

    @Test
    @DisplayName("재고 해제 응답을 받지 못한 요청서는 출고할 수 없다")
    void hqCancel_unknownResult_blocksShipping() throws Exception {
        willThrow(new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE))
                .given(inventoryClient).cancelReservation(anyLong());
        hqCancel("SO-HCN-0001", 0, "취소")
                .andExpect(status().isServiceUnavailable());

        ship("SO-HCN-0001", 1)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_INVALID_STATUS"));

        verify(inventoryClient, never()).confirmReservation(anyLong(), anyString(), any());
        assertThat(savedRow("SO-HCN-0001"))
                .containsEntry("status", "APPROVED")
                .containsEntry("cancelled_by_side", "HQ");
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 1})
    @DisplayName("재고 해제 응답을 받지 못한 뒤에는 처음 누른 화면의 버전이나 새로고침한 화면의 버전으로 다시 취소할 수 있다")
    void hqCancel_retryWithIssuedVersion(long retryVersion) throws Exception {
        willThrow(new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE))
                .willDoNothing()
                .given(inventoryClient).cancelReservation(anyLong());
        hqCancel("SO-HCN-0001", 0, "취소")
                .andExpect(status().isServiceUnavailable());
        assertThat(savedVersion("SO-HCN-0001")).isEqualTo(1L);

        hqCancel("SO-HCN-0001", retryVersion, "취소")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));

        verify(inventoryClient, times(2)).cancelReservation(7L);
    }

    @ParameterizedTest
    @ValueSource(longs = {999, 2, -1})
    @DisplayName("재고 해제 응답을 받지 못한 뒤 발급된 적 없는 버전으로 다시 취소하면 Inventory를 부르지 않고 409 동시 수정을 반환한다")
    void hqCancel_retryWithUnissuedVersion(long retryVersion) throws Exception {
        willThrow(new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE))
                .given(inventoryClient).cancelReservation(anyLong());
        hqCancel("SO-HCN-0001", 0, "취소")
                .andExpect(status().isServiceUnavailable());

        hqCancel("SO-HCN-0001", retryVersion, "취소")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CONCURRENT_MODIFICATION"));

        verify(inventoryClient, times(1)).cancelReservation(anyLong());
        assertThat(savedRow("SO-HCN-0001")).containsEntry("status", "APPROVED");
    }

    @Test
    @DisplayName("재고 해제 응답을 기다리는 사이 다른 직원이 취소를 끝내고 앞 요청에 통신 오류가 나면, 앞 요청도 503이 아니라 취소된 상세를 받는다")
    void hqCancel_unknownResultAfterOtherManagerCancelled() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<MockHttpServletResponse> otherResponse = new AtomicReference<>();
        willAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                otherResponse.set(mockMvc.perform(post(URL + "/SO-HCN-0001/hq-cancel")
                                .header(HttpHeaders.AUTHORIZATION, otherManager())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body(0, "다른 사유")))
                        .andReturn().getResponse());
                throw new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE);
            }
            return null;
        }).given(inventoryClient).cancelReservation(anyLong());

        hqCancel("SO-HCN-0001", 0, "첫 사유")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelledBy").value("HQ002"))
                .andExpect(jsonPath("$.data.cancelReason").value("첫 사유"));

        assertThat(otherResponse.get().getStatus()).isEqualTo(200);
        assertThat(otherResponse.get().getContentAsString(StandardCharsets.UTF_8)).contains("\"status\":\"CANCELLED\"");
        verify(inventoryClient, times(2)).cancelReservation(7L);
        assertThat(savedRow("SO-HCN-0001")).containsEntry("status", "CANCELLED");
    }

    @Test
    @DisplayName("지점이 승인 대기 요청서를 취소하면 지점 취소로 남는다")
    void branchCancel_recordsBranchSide() throws Exception {
        mockMvc.perform(post(URL + "/SO-HCN-0003/cancel")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("BRANCH_STAFF"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(0, "중복 요청으로 취소")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelledBy").value("BR001"))
                .andExpect(jsonPath("$.data.cancelledBySide").value("BRANCH"))
                .andExpect(jsonPath("$.data.hqCancelStarted").value(false));

        verifyNoInteractions(inventoryClient);
        assertThat(savedRow("SO-HCN-0003")).containsEntry("cancelled_by_side", "BRANCH");
    }

    private static String otherManager() {
        Map<String, Object> claims = TestTokens.claims("HQ_MANAGER");
        claims.put("sub", "HQ004");
        claims.put("name", "김재고");
        return "Bearer " + TestTokens.token(claims);
    }

    private static String body(long version, String reason) {
        return """
                {"version": %d, "reason": "%s"}""".formatted(version, reason);
    }

    private ResultActions hqCancel(String soNumber, long version, String reason) throws Exception {
        return hqCancelWith(soNumber, body(version, reason));
    }

    private ResultActions hqCancelWith(String soNumber, String content) throws Exception {
        return mockMvc.perform(post(URL + "/" + soNumber + "/hq-cancel")
                .contentType(MediaType.APPLICATION_JSON)
                .content(content));
    }

    private ResultActions ship(String soNumber, long version) throws Exception {
        return mockMvc.perform(post(URL + "/" + soNumber + "/ship")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"version": %d, "shippedDate": "%s"}""".formatted(version, TODAY)));
    }

    private void deleteFixtures() {
        jdbcTemplate.update("""
                delete from sales_order_lines
                where sales_order_id in (select id from sales_orders where so_number like ?)
                """, SO_PREFIX + "%");
        jdbcTemplate.update("delete from sales_orders where so_number like ?", SO_PREFIX + "%");
    }

    private Long savedVersion(String soNumber) {
        return jdbcTemplate.queryForObject("select version from sales_orders where so_number = ?", Long.class, soNumber);
    }

    private Map<String, Object> savedRow(String soNumber) {
        return jdbcTemplate.queryForMap("""
                select status, cancelled_by, cancel_reason, cancelled_by_side
                from sales_orders where so_number = ?
                """, soNumber);
    }

    private void insertOrder(String soNumber, String status, Long reservationId) {
        jdbcTemplate.update("""
                insert into sales_orders (so_number, branch_code, status, requested_by, requested_by_name,
                                          requested_at, requested_delivery_date, priority, total_quantity, total_amount,
                                          from_warehouse_code, reservation_id)
                values (?, 'WH-BR-001', ?, 'BR001', '이상철', ?, ?, 'NORMAL', 1, 3200, 'WH-HQ-001', ?)
                """, soNumber, status, NOW.minusDays(1), TODAY.plusDays(7), reservationId);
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