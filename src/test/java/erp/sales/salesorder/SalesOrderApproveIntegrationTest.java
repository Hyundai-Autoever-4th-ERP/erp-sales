package erp.sales.salesorder;

import erp.sales.client.inventory.InventoryClient;
import erp.sales.client.inventory.ReservationItem;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class SalesOrderApproveIntegrationTest {

    static final String URL = "/api/v1/sales-orders";
    static final String SO_PREFIX = "SO-APV-";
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
                .defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_MANAGER")))
                .build();
        deleteFixtures();

        insertOrder("SO-APV-0001", "DRAFT");
        insertOrder("SO-APV-0002", "REQUESTED");
        insertOrder("SO-APV-0003", "APPROVING");
        insertOrder("SO-APV-0004", "APPROVED");
        insertOrder("SO-APV-0005", "REJECTED");
        insertOrder("SO-APV-0006", "CANCELLED");
        insertOrder("SO-APV-0007", "REQUESTED");
        insertLine("SO-APV-0002", 1, "OIL-FLT-001", 3);
        insertLine("SO-APV-0002", 2, "AIR-FLT-002", 1);
        insertLine("SO-APV-0003", 1, "OIL-FLT-001", 5);
        insertLine("SO-APV-0007", 1, "OIL-FLT-001", 1);
        jdbcTemplate.update("""
                update sales_orders set from_warehouse_code = 'WH-HQ-001', approval_unknown = true
                where so_number = 'SO-APV-0003'
                """);

        given(inventoryClient.findSupplyWarehouseCode(anyString())).willReturn("WH-HQ-001");
        given(inventoryClient.reserve(anyString(), anyString(), anyString(), anyList())).willReturn(7L);
    }

    @AfterEach
    void tearDown() {
        deleteFixtures();
    }

    @Test
    void approve_cancelledDuringSupplyLookup() {
        given(inventoryClient.findSupplyWarehouseCode("WH-BR-001")).willAnswer(invocation -> {
            jdbcTemplate.update("update sales_orders set status = 'CANCELLED' where so_number = 'SO-APV-0002'");
            return "WH-HQ-001";
        });

        assertThat(approveStatus("SO-APV-0002")).isEqualTo(409);
        verify(inventoryClient, never()).reserve(anyString(), anyString(), anyString(), anyList());
        assertThat(jdbcTemplate.queryForObject(
                "select status from sales_orders where so_number = 'SO-APV-0002'", String.class))
                .isEqualTo("CANCELLED");
    }

    @Test
    @DisplayName("승인 대기 요청서를 승인하면 공급 본사 창고에 요청 번호로 재고를 예약하고 APPROVED가 되며 예약 ID가 남는다")
    void approve() throws Exception {
        approve("SO-APV-0002")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.approvedBy").value("HQ002"))
                .andExpect(jsonPath("$.data.approvedByName").value("박철수"))
                .andExpect(jsonPath("$.data.approvedAt").value(NOW.toString()))
                .andExpect(jsonPath("$.data.rejectedBy").doesNotExist());

        verify(inventoryClient).findSupplyWarehouseCode("WH-BR-001");
        verify(inventoryClient).reserve("SO-APV-0002", "WH-HQ-001", "HQ002",
                List.of(new ReservationItem("OIL-FLT-001", 3), new ReservationItem("AIR-FLT-002", 1)));
        assertThat(savedRow("SO-APV-0002"))
                .containsEntry("status", "APPROVED")
                .containsEntry("from_warehouse_code", "WH-HQ-001")
                .containsEntry("reservation_id", 7L)
                .containsEntry("approved_by", "HQ002");
    }

    @Test
    @DisplayName("관리자도 승인 대기 요청서를 승인할 수 있고, 재고를 예약해 APPROVED가 된다")
    void approve_byAdmin() throws Exception {
        mockMvc.perform(post(URL + "/SO-APV-0002/approve")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.approvedBy").value("HQ002"));

        verify(inventoryClient).reserve(eq("SO-APV-0002"), eq("WH-HQ-001"), eq("HQ002"), anyList());
        assertThat(savedRow("SO-APV-0002")).containsEntry("status", "APPROVED");
    }

    @Test
    @DisplayName("승인 처리 중인 요청서를 다시 승인하면 창고를 다시 찾지 않고 처음 정한 창고로 예약해 APPROVED가 된다")
    void approve_retryApproving() throws Exception {
        approve("SO-APV-0003")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        verify(inventoryClient, never()).findSupplyWarehouseCode(anyString());
        verify(inventoryClient).reserve("SO-APV-0003", "WH-HQ-001", "HQ002",
                List.of(new ReservationItem("OIL-FLT-001", 5)));
        assertThat(savedRow("SO-APV-0003")).containsEntry("reservation_id", 7L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"SO-APV-0004", "SO-APV-0005", "SO-APV-0006"})
    @DisplayName("승인·반려·취소된 요청서를 승인하면 Inventory를 부르지 않고 409를 반환한다")
    void approve_invalidStatus(String soNumber) throws Exception {
        approve(soNumber)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_INVALID_STATUS"));

        verifyNoInteractions(inventoryClient);
    }

    @Test
    @DisplayName("임시저장·없는 요청서를 승인하면 Inventory를 부르지 않고 404를 반환한다")
    void approve_notFound() throws Exception {
        approve("SO-APV-0001")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_NOT_FOUND"));
        approve("SO-APV-9999")
                .andExpect(status().isNotFound());

        verifyNoInteractions(inventoryClient);
    }

    @Test
    @DisplayName("이미 승인한 요청서를 다시 승인하거나 반려하면 409를 반환하고 재고는 한 번만 예약한다")
    void approve_twice() throws Exception {
        approve("SO-APV-0002").andExpect(status().isOk());

        approve("SO-APV-0002")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_INVALID_STATUS"));
        reject("SO-APV-0002")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_INVALID_STATUS"));

        verify(inventoryClient, times(1)).reserve(anyString(), anyString(), anyString(), anyList());
    }

    @Test
    @DisplayName("공급 창고를 찾지 못하면 409이고 예약하지 않으며 승인 대기로 남는다")
    void approve_invalidSupplyWarehouse() throws Exception {
        given(inventoryClient.findSupplyWarehouseCode(anyString()))
                .willThrow(new BusinessException(ErrorCode.INVALID_SUPPLY_WAREHOUSE));

        approve("SO-APV-0002")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("INVALID_SUPPLY_WAREHOUSE"));

        verify(inventoryClient, never()).reserve(anyString(), anyString(), anyString(), anyList());
        assertThat(savedRow("SO-APV-0002")).containsEntry("status", "REQUESTED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"SALES_ORDER_INSUFFICIENT_STOCK", "INVALID_SUPPLY_WAREHOUSE", "SALES_ORDER_RESERVATION_RELEASED"})
    @DisplayName("Inventory가 예약을 거절하면 409이고 승인 대기로 되돌아가 반려할 수 있다")
    void approve_rejectedByInventory(String errorCode) throws Exception {
        given(inventoryClient.reserve(anyString(), anyString(), anyString(), anyList()))
                .willThrow(new BusinessException(ErrorCode.valueOf(errorCode)));

        approve("SO-APV-0002")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value(errorCode));

        Map<String, Object> row = savedRow("SO-APV-0002");
        assertThat(row).containsEntry("status", "REQUESTED");
        assertThat(row.get("from_warehouse_code")).isNull();
        assertThat(row.get("reservation_id")).isNull();
        reject("SO-APV-0002").andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"SALES_ORDER_INSUFFICIENT_STOCK", "INVALID_SUPPLY_WAREHOUSE"})
    @DisplayName("승인 처리 중인 요청서를 다시 승인했는데 거절되면, 앞 시도의 요청이 늦게 재고를 잡을 수 있으므로 승인 처리 중으로 남고 반려·취소를 막는다")
    void approve_retryRejected_keepsApproving(String errorCode) throws Exception {
        given(inventoryClient.reserve(anyString(), anyString(), anyString(), anyList()))
                .willThrow(new BusinessException(ErrorCode.valueOf(errorCode)));

        approve("SO-APV-0003")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_STILL_APPROVING"));

        assertThat(savedRow("SO-APV-0003"))
                .containsEntry("status", "APPROVING")
                .containsEntry("from_warehouse_code", "WH-HQ-001");
        reject("SO-APV-0003")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_APPROVING"));
        cancel("SO-APV-0003", version("SO-APV-0003"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_APPROVING"));
    }

    @Test
    @DisplayName("다시 승인할 때 같은 요청 번호의 예약이 이미 해제됐다는 응답은 늦게 온 요청도 새로 잡지 못하므로 승인 대기로 되돌린다")
    void approve_retryReservationReleased_revertsToRequested() throws Exception {
        given(inventoryClient.reserve(anyString(), anyString(), anyString(), anyList()))
                .willThrow(new BusinessException(ErrorCode.SALES_ORDER_RESERVATION_RELEASED));

        approve("SO-APV-0003")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_RESERVATION_RELEASED"));

        assertThat(savedRow("SO-APV-0003")).containsEntry("status", "REQUESTED");
        reject("SO-APV-0003").andExpect(status().isOk());
    }

    @Test
    @DisplayName("첫 승인의 예약 요청이 도착하기 전에 재승인이 재고 부족으로 거절되면 승인 처리 중으로 남고, 첫 요청이 늦게 재고를 잡으면 승인된다")
    void approve_retryRejectedBeforeFirstArrives_firstLateSuccessApproves() throws Exception {
        CountDownLatch firstCalled = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        given(inventoryClient.reserve(anyString(), anyString(), anyString(), anyList()))
                .willAnswer(invocation -> {
                    firstCalled.countDown();
                    releaseFirst.await(5, TimeUnit.SECONDS);
                    return 7L;
                })
                .willThrow(new BusinessException(ErrorCode.SALES_ORDER_INSUFFICIENT_STOCK));

        CompletableFuture<Integer> first = CompletableFuture.supplyAsync(() -> approveStatus("SO-APV-0002"));
        assertThat(firstCalled.await(5, TimeUnit.SECONDS)).isTrue();

        approve("SO-APV-0002")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_STILL_APPROVING"));
        assertThat(savedRow("SO-APV-0002")).containsEntry("status", "APPROVING");
        reject("SO-APV-0002")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_APPROVING"));
        releaseFirst.countDown();

        assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(savedRow("SO-APV-0002"))
                .containsEntry("status", "APPROVED")
                .containsEntry("reservation_id", 7L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"reject", "cancel"})
    @DisplayName("두 승인 요청이 모두 재고 부족으로 거절되면, 먼저 끝난 요청은 승인 처리 중으로 남기고 마지막 요청이 승인 대기로 되돌려 반려·취소할 수 있다")
    void approve_bothAttemptsRejected_revertsToRequested(String action) throws Exception {
        CountDownLatch firstCalled = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        given(inventoryClient.reserve(anyString(), anyString(), anyString(), anyList()))
                .willAnswer(invocation -> {
                    firstCalled.countDown();
                    releaseFirst.await(5, TimeUnit.SECONDS);
                    throw new BusinessException(ErrorCode.SALES_ORDER_INSUFFICIENT_STOCK);
                })
                .willThrow(new BusinessException(ErrorCode.SALES_ORDER_INSUFFICIENT_STOCK));

        CompletableFuture<Integer> first = CompletableFuture.supplyAsync(() -> approveStatus("SO-APV-0002"));
        assertThat(firstCalled.await(5, TimeUnit.SECONDS)).isTrue();

        approve("SO-APV-0002")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_STILL_APPROVING"));
        assertThat(savedRow("SO-APV-0002")).containsEntry("status", "APPROVING");
        releaseFirst.countDown();

        assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        assertThat(savedRow("SO-APV-0002"))
                .containsEntry("status", "REQUESTED")
                .containsEntry("approval_pending", 0)
                .containsEntry("approval_unknown", false);
        if (action.equals("reject")) {
            reject("SO-APV-0002").andExpect(status().isOk());
        } else {
            cancel("SO-APV-0002", version("SO-APV-0002")).andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("예약 결과를 모르면 503이고 승인 처리 중으로 남아 지점 취소·본사 반려를 막고, 다시 승인하면 같은 창고로 예약해 승인된다")
    void approve_unknownResult_blocksCancel_retryApproves() throws Exception {
        given(inventoryClient.reserve(anyString(), anyString(), anyString(), anyList()))
                .willThrow(new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE))
                .willReturn(7L);

        approve("SO-APV-0002")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("INVENTORY_SERVICE_UNAVAILABLE"));
        assertThat(savedRow("SO-APV-0002"))
                .containsEntry("status", "APPROVING")
                .containsEntry("from_warehouse_code", "WH-HQ-001");

        cancel("SO-APV-0002", version("SO-APV-0002"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_APPROVING"));
        reject("SO-APV-0002")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_APPROVING"));

        given(inventoryClient.findSupplyWarehouseCode(anyString())).willReturn("WH-HQ-002");
        approve("SO-APV-0002")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        List<ReservationItem> items = List.of(new ReservationItem("OIL-FLT-001", 3), new ReservationItem("AIR-FLT-002", 1));
        verify(inventoryClient, times(2)).reserve("SO-APV-0002", "WH-HQ-001", "HQ002", items);
        assertThat(savedRow("SO-APV-0002"))
                .containsEntry("from_warehouse_code", "WH-HQ-001")
                .containsEntry("reservation_id", 7L);
    }

    @Test
    @DisplayName("먼저 시작한 승인 시도의 거절 응답이 늦게 오면, 그 뒤에 시작한 시도의 결과를 모르므로 승인 처리 중으로 남긴다")
    void approve_lateRejectionOfOldAttempt_keepsApproving() throws Exception {
        CountDownLatch firstCalled = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        given(inventoryClient.reserve(anyString(), anyString(), anyString(), anyList()))
                .willAnswer(invocation -> {
                    firstCalled.countDown();
                    releaseFirst.await(5, TimeUnit.SECONDS);
                    throw new BusinessException(ErrorCode.SALES_ORDER_INSUFFICIENT_STOCK);
                })
                .willThrow(new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE));

        CompletableFuture<Integer> first = CompletableFuture.supplyAsync(() -> approveStatus("SO-APV-0002"));
        assertThat(firstCalled.await(5, TimeUnit.SECONDS)).isTrue();

        approve("SO-APV-0002").andExpect(status().isServiceUnavailable());
        releaseFirst.countDown();

        assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(409);
        assertThat(savedRow("SO-APV-0002"))
                .containsEntry("status", "APPROVING")
                .containsEntry("from_warehouse_code", "WH-HQ-001");
    }

    @Test
    @DisplayName("다른 시도가 먼저 승인한 뒤 늦게 온 예약 성공 응답은 승인을 다시 하지 않고 승인된 상세를 돌려준다")
    void approve_lateSuccessAfterOtherAttemptCompleted() throws Exception {
        CountDownLatch firstCalled = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        given(inventoryClient.reserve(anyString(), anyString(), anyString(), anyList()))
                .willAnswer(invocation -> {
                    firstCalled.countDown();
                    releaseFirst.await(5, TimeUnit.SECONDS);
                    return 7L;
                })
                .willReturn(7L);

        CompletableFuture<Integer> first = CompletableFuture.supplyAsync(() -> approveStatus("SO-APV-0002"));
        assertThat(firstCalled.await(5, TimeUnit.SECONDS)).isTrue();

        approve("SO-APV-0002").andExpect(status().isOk());
        long approvedVersion = version("SO-APV-0002");
        releaseFirst.countDown();

        assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(savedRow("SO-APV-0002"))
                .containsEntry("status", "APPROVED")
                .containsEntry("reservation_id", 7L);
        assertThat(version("SO-APV-0002")).isEqualTo(approvedVersion);
    }

    @Test
    @DisplayName("승인된 요청서는 최신 버전으로도 지점이 취소할 수 없어 409, 승인 전에 연 화면의 버전이면 409 동시 수정을 반환한다")
    void cancel_afterApproved() throws Exception {
        long openedVersion = version("SO-APV-0002");
        approve("SO-APV-0002").andExpect(status().isOk());

        cancel("SO-APV-0002", version("SO-APV-0002"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_INVALID_STATUS"));
        cancel("SO-APV-0002", openedVersion)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CONCURRENT_MODIFICATION"));
    }

    @Test
    @DisplayName("승인·반려 후 본사 목록의 상태 탭 건수에 반영된다")
    void list_statusCountsAfterApprove() throws Exception {
        approve("SO-APV-0002").andExpect(status().isOk());
        reject("SO-APV-0007").andExpect(status().isOk());

        mockMvc.perform(get(URL).param("keyword", SO_PREFIX))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.statusCounts.approved").value(2))
                .andExpect(jsonPath("$.data.statusCounts.rejected").value(2))
                .andExpect(jsonPath("$.data.statusCounts.requested").value(0));
    }

    private ResultActions approve(String soNumber) throws Exception {
        return mockMvc.perform(post(URL + "/" + soNumber + "/approve"));
    }

    private int approveStatus(String soNumber) {
        try {
            return approve(soNumber).andReturn().getResponse().getStatus();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private ResultActions reject(String soNumber) throws Exception {
        return mockMvc.perform(post(URL + "/" + soNumber + "/reject")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"reason": "반려"}"""));
    }

    private ResultActions cancel(String soNumber, long version) throws Exception {
        return mockMvc.perform(post(URL + "/" + soNumber + "/cancel")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("BRANCH_STAFF"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"version": %d, "reason": "필요 없음"}""".formatted(version)));
    }

    private long version(String soNumber) {
        return jdbcTemplate.queryForObject("select version from sales_orders where so_number = ?", Long.class, soNumber);
    }

    private Map<String, Object> savedRow(String soNumber) {
        return jdbcTemplate.queryForMap("""
                select status, from_warehouse_code, reservation_id, approved_by, approval_pending, approval_unknown
                from sales_orders where so_number = ?
                """, soNumber);
    }

    private void insertOrder(String soNumber, String status) {
        jdbcTemplate.update("""
                insert into sales_orders (so_number, branch_code, status, requested_by, requested_by_name,
                                          requested_at, requested_delivery_date, priority, total_quantity, total_amount)
                values (?, 'WH-BR-001', ?, 'BR001', '이상철', ?, ?, 'NORMAL', 1, 3200)
                """, soNumber, status, NOW, TODAY.plusDays(7));
    }

    private void insertLine(String soNumber, int lineNo, String sku, int quantity) {
        jdbcTemplate.update("""
                insert into sales_order_lines (sales_order_id, line_no, sku, name_snapshot, unit_snapshot,
                                               unit_price_snapshot, quantity, priority)
                values ((select id from sales_orders where so_number = ?), ?, ?, ?, 'EA', 3200, ?, 'NORMAL')
                """, soNumber, lineNo, sku, sku, quantity);
    }

    private void deleteFixtures() {
        jdbcTemplate.update("""
                delete from sales_order_lines
                where sales_order_id in (select id from sales_orders where so_number like ?)
                """, SO_PREFIX + "%");
        jdbcTemplate.update("delete from sales_orders where so_number like ?", SO_PREFIX + "%");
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