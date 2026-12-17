package erp.sales.salesorder;

import com.jayway.jsonpath.JsonPath;
import erp.sales.client.inventory.InventoryClient;
import erp.sales.client.inventory.ReceivedItem;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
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
class SalesOrderReceiveIntegrationTest {

    static final String URL = "/api/v1/sales-orders";
    static final String SO_PREFIX = "SO-ARV-";
    static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 9, 10, 30, 15);
    static final LocalDate TODAY = NOW.toLocalDate();
    static final List<ReceivedItem> ITEMS = List.of(new ReceivedItem("OIL-FLT-001", 3), new ReceivedItem("AIR-FLT-002", 1));
    static final String AS_SHIPPED = """
            {"version": 0, "items": [{"sku": "OIL-FLT-001", "receivedQuantity": 3}, {"sku": "AIR-FLT-002", "receivedQuantity": 1}]}""";
    static final String WITH_DISCREPANCY = """
            {"version": 0, "items": [{"sku": "OIL-FLT-001", "receivedQuantity": 2}, {"sku": "AIR-FLT-002", "receivedQuantity": 0}],
             "discrepancyReason": "MISSING", "memo": "박스 하나 누락"}""";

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
                .defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("BRANCH_STAFF")))
                .build();
        deleteFixtures();

        insertOrder("SO-ARV-0001", "WH-BR-001", "SHIPPED");
        insertOrder("SO-ARV-0002", "WH-BR-001", "APPROVED");
        insertOrder("SO-ARV-0003", "WH-BR-001", "RECEIVED");
        insertOrder("SO-ARV-0004", "WH-BR-002", "SHIPPED");
        insertOrder("SO-ARV-0005", "WH-BR-001", "DRAFT");
        insertLine("SO-ARV-0001", 1, "OIL-FLT-001", 3);
        insertLine("SO-ARV-0001", 2, "AIR-FLT-002", 1);
    }

    @AfterEach
    void tearDown() {
        deleteFixtures();
    }

    @Test
    @DisplayName("지점 직원이 배송 중인 요청서를 도착 확인하면 요청 수량 전부를 지점 재고에 반영하고 RECEIVED가 되며 수령자·시각이 남는다")
    void receive() throws Exception {
        receive("SO-ARV-0001", 0)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECEIVED"))
                .andExpect(jsonPath("$.data.receivedBy").value("BR001"))
                .andExpect(jsonPath("$.data.receivedByName").value("이상철"))
                .andExpect(jsonPath("$.data.receivedAt").value(NOW.toString()));

        verify(inventoryClient).receiveAtBranch("SO-ARV-0001", "WH-BR-001", "BR001", ITEMS);
        assertThat(savedRow("SO-ARV-0001"))
                .containsEntry("status", "RECEIVED")
                .containsEntry("received_by", "BR001");
        assertThat(savedReceivedQuantities("SO-ARV-0001")).containsExactly(3, 1);
    }

    @Test
    @DisplayName("출고 수량과 다르게 도착하면 도착 수량만큼만 지점 재고에 반영하고 차이 사유·메모와 품목별 도착 수량이 남는다")
    void receive_withDiscrepancy() throws Exception {
        receive("SO-ARV-0001", WITH_DISCREPANCY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECEIVED"))
                .andExpect(jsonPath("$.data.receiveDiscrepancyReason").value("MISSING"))
                .andExpect(jsonPath("$.data.receiveMemo").value("박스 하나 누락"))
                .andExpect(jsonPath("$.data.lines[0].quantity").value(3))
                .andExpect(jsonPath("$.data.lines[0].receivedQuantity").value(2))
                .andExpect(jsonPath("$.data.lines[1].receivedQuantity").value(0));

        verify(inventoryClient).receiveAtBranch("SO-ARV-0001", "WH-BR-001", "BR001",
                List.of(new ReceivedItem("OIL-FLT-001", 2), new ReceivedItem("AIR-FLT-002", 0)));
        assertThat(savedReceivedQuantities("SO-ARV-0001")).containsExactly(2, 0);
        assertThat(jdbcTemplate.queryForMap(
                "select receive_discrepancy_reason, receive_memo from sales_orders where so_number = ?", "SO-ARV-0001"))
                .containsEntry("receive_discrepancy_reason", "MISSING")
                .containsEntry("receive_memo", "박스 하나 누락");
    }

    @Test
    @DisplayName("도착 수량·차이 사유·메모가 규칙에 맞지 않으면 Inventory를 부르지 않고 400이며 도착 확인이 시작되지 않는다")
    void receive_invalidArrival() throws Exception {
        List<String> invalidBodies = List.of(
                """
                {"version": 0}""",
                """
                {"version": 0, "items": []}""",
                """
                {"version": 0, "items": [null]}""",
                """
                {"version": 0, "items": [{"sku": "OIL-FLT-001", "receivedQuantity": 3}, null]}""",
                """
                {"version": 0, "items": [{"sku": "OIL-FLT-001", "receivedQuantity": 4}, {"sku": "AIR-FLT-002", "receivedQuantity": 1}]}""",
                """
                {"version": 0, "items": [{"sku": "OIL-FLT-001", "receivedQuantity": -1}, {"sku": "AIR-FLT-002", "receivedQuantity": 1}],
                 "discrepancyReason": "MISSING"}""",
                """
                {"version": 0, "items": [{"sku": "OIL-FLT-001", "receivedQuantity": 3}]}""",
                """
                {"version": 0, "items": [{"sku": "OIL-FLT-001", "receivedQuantity": 3}, {"sku": "OIL-FLT-001", "receivedQuantity": 3},
                 {"sku": "AIR-FLT-002", "receivedQuantity": 1}]}""",
                """
                {"version": 0, "items": [{"sku": "OIL-FLT-001", "receivedQuantity": 3}, {"sku": "BRK-PAD-001", "receivedQuantity": 1}]}""",
                """
                {"version": 0, "items": [{"sku": "OIL-FLT-001", "receivedQuantity": 3}, {"sku": "AIR-FLT-002"}]}""",
                """
                {"version": 0, "items": [{"sku": "OIL-FLT-001", "receivedQuantity": 2}, {"sku": "AIR-FLT-002", "receivedQuantity": 1}]}""",
                """
                {"version": 0, "items": [{"sku": "OIL-FLT-001", "receivedQuantity": 3}, {"sku": "AIR-FLT-002", "receivedQuantity": 1}],
                 "discrepancyReason": "DAMAGED"}""",
                """
                {"version": 0, "items": [{"sku": "OIL-FLT-001", "receivedQuantity": 2}, {"sku": "AIR-FLT-002", "receivedQuantity": 1}],
                 "discrepancyReason": "OTHER"}""",
                """
                {"version": 0, "items": [{"sku": "OIL-FLT-001", "receivedQuantity": 2}, {"sku": "AIR-FLT-002", "receivedQuantity": 1}],
                 "discrepancyReason": "LOST"}""",
                """
                {"version": 0, "items": [{"sku": "OIL-FLT-001", "receivedQuantity": 3}, {"sku": "AIR-FLT-002", "receivedQuantity": 1}],
                 "memo": "%s"}""".formatted("a".repeat(501)));

        for (String body : invalidBodies) {
            receive("SO-ARV-0001", body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        }

        verifyNoInteractions(inventoryClient);
        assertThat(savedRow("SO-ARV-0001"))
                .containsEntry("status", "SHIPPED")
                .containsEntry("received_by", null);
        assertThat(savedReceivedQuantities("SO-ARV-0001")).containsOnlyNulls();
        assertThat(savedVersion("SO-ARV-0001")).isEqualTo(0L);
        mockMvc.perform(get(URL + "/SO-ARV-0001"))
                .andExpect(jsonPath("$.data.receivingStarted").value(false))
                .andExpect(jsonPath("$.data.lines[0].receivedQuantity").doesNotExist());
    }

    @Test
    @DisplayName("지점 입고 응답을 받지 못한 뒤 처음과 다른 도착 수량으로 다시 확인하면 Inventory를 부르지 않고 409이며, 처음과 같은 내용이면 처리된다")
    void receive_retryWithDifferentArrival() throws Exception {
        willThrow(new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE))
                .willDoNothing()
                .given(inventoryClient).receiveAtBranch(anyString(), anyString(), anyString(), anyList());

        receive("SO-ARV-0001", WITH_DISCREPANCY)
                .andExpect(status().isServiceUnavailable());
        receive("SO-ARV-0001", AS_SHIPPED)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_ARRIVAL_MISMATCH"));
        verify(inventoryClient, times(1)).receiveAtBranch(anyString(), anyString(), anyString(), anyList());

        receive("SO-ARV-0001", WITH_DISCREPANCY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECEIVED"))
                .andExpect(jsonPath("$.data.lines[0].receivedQuantity").value(2));
        verify(inventoryClient, times(2)).receiveAtBranch("SO-ARV-0001", "WH-BR-001", "BR001",
                List.of(new ReceivedItem("OIL-FLT-001", 2), new ReceivedItem("AIR-FLT-002", 0)));
    }

    @Test
    @DisplayName("도착 확인한 요청서를 새 버전으로 다시 확인하면 409이고 지점 재고는 한 번만 늘린다")
    void receive_twice() throws Exception {
        String response = receive("SO-ARV-0001", 0)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Number latestVersion = JsonPath.read(response, "$.data.version");

        receive("SO-ARV-0001", latestVersion.longValue())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_INVALID_STATUS"));

        verify(inventoryClient, times(1)).receiveAtBranch(anyString(), anyString(), anyString(), anyList());
    }

    @ParameterizedTest
    @ValueSource(strings = {"HQ_MANAGER", "HQ_STAFF", "ADMIN"})
    @DisplayName("지점 사용자가 아니면 도착 확인할 수 없어 403이고 재고를 건드리지 않는다")
    void receive_forbidden(String role) throws Exception {
        mockMvc.perform(post(URL + "/SO-ARV-0001/receive")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(role))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(AS_SHIPPED))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));

        verifyNoInteractions(inventoryClient);
        assertThat(savedRow("SO-ARV-0001")).containsEntry("status", "SHIPPED");
    }

    @Test
    @DisplayName("지점장도 자기 지점 요청서를 도착 확인할 수 있다")
    void receive_branchManager() throws Exception {
        mockMvc.perform(post(URL + "/SO-ARV-0001/receive")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("BRANCH_MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(AS_SHIPPED))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECEIVED"));
    }

    @Test
    @DisplayName("다른 지점의 요청서나 없는 요청서를 도착 확인하면 404이고 재고를 건드리지 않는다")
    void receive_notFound() throws Exception {
        receive("SO-ARV-0004", 0)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_NOT_FOUND"));
        receive("SO-ARV-9999", 0)
                .andExpect(status().isNotFound());

        verifyNoInteractions(inventoryClient);
        assertThat(savedRow("SO-ARV-0004")).containsEntry("status", "SHIPPED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"SO-ARV-0002", "SO-ARV-0003", "SO-ARV-0005"})
    @DisplayName("출고 대기·이미 도착·작성 중인 요청서를 도착 확인하면 Inventory를 부르지 않고 409를 반환한다")
    void receive_invalidStatus(String soNumber) throws Exception {
        receive(soNumber, 0)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_INVALID_STATUS"));

        verifyNoInteractions(inventoryClient);
    }

    @Test
    @DisplayName("화면을 연 뒤 버전이 바뀌었으면 Inventory를 부르지 않고 409 동시 수정을 반환한다")
    void receive_staleVersion() throws Exception {
        receive("SO-ARV-0001", 5)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CONCURRENT_MODIFICATION"));

        verifyNoInteractions(inventoryClient);
    }

    @Test
    @DisplayName("version을 보내지 않으면 400을 반환한다")
    void receive_missingVersion() throws Exception {
        mockMvc.perform(post(URL + "/SO-ARV-0001/receive")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

        verifyNoInteractions(inventoryClient);
    }

    @Test
    @DisplayName("지점 입고 결과를 받지 못하면 503이고 SHIPPED로 남으며, 상세에는 처음 검수 내용이 보이지만 수령자는 아직 보이지 않는다")
    void receive_inventoryFailed() throws Exception {
        willThrow(new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE))
                .given(inventoryClient).receiveAtBranch(anyString(), anyString(), anyString(), anyList());

        receive("SO-ARV-0001", 0)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("INVENTORY_SERVICE_UNAVAILABLE"));

        assertThat(savedRow("SO-ARV-0001"))
                .containsEntry("status", "SHIPPED")
                .containsEntry("received_by", "BR001");
        mockMvc.perform(get(URL + "/SO-ARV-0001"))
                .andExpect(jsonPath("$.data.status").value("SHIPPED"))
                .andExpect(jsonPath("$.data.receivingStarted").value(true))
                .andExpect(jsonPath("$.data.lines[0].receivedQuantity").value(3))
                .andExpect(jsonPath("$.data.lines[1].receivedQuantity").value(1))
                .andExpect(jsonPath("$.data.receivedBy").doesNotExist());
    }

    @Test
    @DisplayName("지점 입고 응답을 받지 못한 뒤 다른 직원이 상세의 처음 검수 내용을 그대로 보내 다시 확인하면 처리되고, 지점 재고는 처음 내용으로만 요청한다")
    void receive_retryByOtherStaffWithInProgressArrival() throws Exception {
        willThrow(new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE))
                .willDoNothing()
                .given(inventoryClient).receiveAtBranch(anyString(), anyString(), anyString(), anyList());
        receive("SO-ARV-0001", WITH_DISCREPANCY)
                .andExpect(status().isServiceUnavailable());

        String detail = mockMvc.perform(get(URL + "/SO-ARV-0001")
                        .header(HttpHeaders.AUTHORIZATION, otherStaff()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SHIPPED"))
                .andExpect(jsonPath("$.data.receivingStarted").value(true))
                .andExpect(jsonPath("$.data.lines[0].receivedQuantity").value(2))
                .andExpect(jsonPath("$.data.lines[1].receivedQuantity").value(0))
                .andExpect(jsonPath("$.data.receiveDiscrepancyReason").value("MISSING"))
                .andExpect(jsonPath("$.data.receiveMemo").value("박스 하나 누락"))
                .andExpect(jsonPath("$.data.receivedBy").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        Number version = JsonPath.read(detail, "$.data.version");
        String retryBody = """
                {"version": %d, "items": [{"sku": "OIL-FLT-001", "receivedQuantity": %d}, {"sku": "AIR-FLT-002", "receivedQuantity": %d}],
                 "discrepancyReason": "%s", "memo": "%s"}""".formatted(
                version.longValue(),
                ((Number) JsonPath.read(detail, "$.data.lines[0].receivedQuantity")).intValue(),
                ((Number) JsonPath.read(detail, "$.data.lines[1].receivedQuantity")).intValue(),
                JsonPath.<String>read(detail, "$.data.receiveDiscrepancyReason"),
                JsonPath.<String>read(detail, "$.data.receiveMemo"));

        mockMvc.perform(post(URL + "/SO-ARV-0001/receive")
                        .header(HttpHeaders.AUTHORIZATION, otherStaff())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(retryBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECEIVED"))
                .andExpect(jsonPath("$.data.receivedBy").value("BR001"));

        List<ReceivedItem> firstArrival = List.of(new ReceivedItem("OIL-FLT-001", 2), new ReceivedItem("AIR-FLT-002", 0));
        verify(inventoryClient, times(2)).receiveAtBranch("SO-ARV-0001", "WH-BR-001", "BR001", firstArrival);
        verify(inventoryClient, never()).receiveAtBranch(anyString(), anyString(), anyString(),
                argThat(items -> !items.equals(firstArrival)));
        assertThat(savedReceivedQuantities("SO-ARV-0001")).containsExactly(2, 0);
    }

    @Test
    @DisplayName("지점 입고 응답을 받지 못해 다른 지점 직원이 같은 화면에서 다시 확인하면, 처음 수령자로 지점 입고를 요청하고 처음 수령자·시각이 남는다")
    void receive_retryByOtherStaff_keepsFirstReceiver() throws Exception {
        willThrow(new BusinessException(ErrorCode.INVENTORY_SERVICE_UNAVAILABLE))
                .willDoNothing()
                .given(inventoryClient).receiveAtBranch(anyString(), anyString(), anyString(), anyList());

        receive("SO-ARV-0001", 0)
                .andExpect(status().isServiceUnavailable());

        mockMvc.perform(post(URL + "/SO-ARV-0001/receive")
                        .header(HttpHeaders.AUTHORIZATION, otherStaff())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(AS_SHIPPED))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECEIVED"))
                .andExpect(jsonPath("$.data.receivedBy").value("BR001"))
                .andExpect(jsonPath("$.data.receivedByName").value("이상철"))
                .andExpect(jsonPath("$.data.receivedAt").value(NOW.toString()));

        verify(inventoryClient, times(2)).receiveAtBranch("SO-ARV-0001", "WH-BR-001", "BR001", ITEMS);
        verify(inventoryClient, never()).receiveAtBranch(anyString(), anyString(), eq("BR003"), anyList());
    }

    @Test
    @DisplayName("지점 입고가 거절되면 409이고 SHIPPED로 남으며, 도착 확인 시작 기록이 지워져 상세에 검수 내용이 보이지 않는다")
    void receive_rejected() throws Exception {
        willThrow(new BusinessException(ErrorCode.SALES_ORDER_ARRIVAL_REJECTED))
                .given(inventoryClient).receiveAtBranch(anyString(), anyString(), anyString(), anyList());

        receive("SO-ARV-0001", WITH_DISCREPANCY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_ARRIVAL_REJECTED"));

        Map<String, Object> row = savedRow("SO-ARV-0001");
        assertThat(row).containsEntry("status", "SHIPPED");
        assertThat(row.get("received_by")).isNull();
        assertThat(row.get("received_at")).isNull();
        assertThat(savedReceivedQuantities("SO-ARV-0001")).containsOnlyNulls();
        assertThat(savedVersion("SO-ARV-0001")).isEqualTo(2L);
        mockMvc.perform(get(URL + "/SO-ARV-0001"))
                .andExpect(jsonPath("$.data.status").value("SHIPPED"))
                .andExpect(jsonPath("$.data.version").value(2))
                .andExpect(jsonPath("$.data.receivingStarted").value(false))
                .andExpect(jsonPath("$.data.receiveDiscrepancyReason").doesNotExist())
                .andExpect(jsonPath("$.data.receiveMemo").doesNotExist())
                .andExpect(jsonPath("$.data.lines[0].receivedQuantity").doesNotExist());
    }

    @Test
    @DisplayName("지점 입고가 거절된 뒤 새로고침한 화면의 버전으로 다른 도착 수량을 보내면 처리되고, 지점 재고는 새 수량으로 한 번만 요청한다")
    void receive_retryAfterRejectedWithDifferentArrival() throws Exception {
        willThrow(new BusinessException(ErrorCode.SALES_ORDER_ARRIVAL_REJECTED))
                .willDoNothing()
                .given(inventoryClient).receiveAtBranch(anyString(), anyString(), anyString(), anyList());
        receive("SO-ARV-0001", 0)
                .andExpect(status().isConflict());

        mockMvc.perform(post(URL + "/SO-ARV-0001/receive")
                        .header(HttpHeaders.AUTHORIZATION, otherStaff())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(WITH_DISCREPANCY.replace("\"version\": 0", "\"version\": 2")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECEIVED"))
                .andExpect(jsonPath("$.data.receivedBy").value("BR003"))
                .andExpect(jsonPath("$.data.receiveDiscrepancyReason").value("MISSING"))
                .andExpect(jsonPath("$.data.lines[0].receivedQuantity").value(2))
                .andExpect(jsonPath("$.data.lines[1].receivedQuantity").value(0));

        List<ReceivedItem> newArrival = List.of(new ReceivedItem("OIL-FLT-001", 2), new ReceivedItem("AIR-FLT-002", 0));
        verify(inventoryClient).receiveAtBranch("SO-ARV-0001", "WH-BR-001", "BR001", ITEMS);
        verify(inventoryClient).receiveAtBranch("SO-ARV-0001", "WH-BR-001", "BR003", newArrival);
        verify(inventoryClient, times(2)).receiveAtBranch(anyString(), anyString(), anyString(), anyList());
        assertThat(savedReceivedQuantities("SO-ARV-0001")).containsExactly(2, 0);
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 1, 999, -1})
    @DisplayName("지점 입고가 거절된 뒤에는 새로고침한 화면의 버전으로만 다시 확인할 수 있고, 처음 누른 화면의 버전이나 그 밖의 값은 Inventory를 부르지 않고 409 동시 수정을 반환한다")
    void receive_retryAfterRejectedWithStaleVersion(long retryVersion) throws Exception {
        willThrow(new BusinessException(ErrorCode.SALES_ORDER_ARRIVAL_REJECTED))
                .given(inventoryClient).receiveAtBranch(anyString(), anyString(), anyString(), anyList());
        receive("SO-ARV-0001", 0)
                .andExpect(status().isConflict());

        receive("SO-ARV-0001", retryVersion)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CONCURRENT_MODIFICATION"));

        verify(inventoryClient, times(1)).receiveAtBranch(anyString(), anyString(), anyString(), anyList());
        assertThat(savedRow("SO-ARV-0001")).containsEntry("status", "SHIPPED");
        assertThat(savedVersion("SO-ARV-0001")).isEqualTo(2L);
    }

    @Test
    @DisplayName("지점 입고 거절로 시작 기록이 지워지는 사이 다른 직원의 같은 내용 요청이 지점 재고에 반영되면, 그 요청의 수령자·검수 내용으로 도착한다")
    void receive_acceptedWhileOtherAttemptRejected() throws Exception {
        CountDownLatch firstCalled = new CountDownLatch(1);
        CountDownLatch secondCalled = new CountDownLatch(1);
        CountDownLatch firstDone = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        willAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                firstCalled.countDown();
                secondCalled.await(10, TimeUnit.SECONDS);
                throw new BusinessException(ErrorCode.SALES_ORDER_ARRIVAL_REJECTED);
            }
            secondCalled.countDown();
            firstDone.await(10, TimeUnit.SECONDS);
            return null;
        }).given(inventoryClient).receiveAtBranch(anyString(), anyString(), anyString(), anyList());

        CompletableFuture<MockHttpServletResponse> first =
                CompletableFuture.supplyAsync(() -> receiveResponse(TestTokens.bearer("BRANCH_STAFF")));
        assertThat(firstCalled.await(10, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<MockHttpServletResponse> second =
                CompletableFuture.supplyAsync(() -> receiveResponse(otherStaff()));

        MockHttpServletResponse firstResponse = first.get(10, TimeUnit.SECONDS);
        assertThat(firstResponse.getStatus()).isEqualTo(409);
        assertThat(savedRow("SO-ARV-0001").get("received_by")).isNull();
        firstDone.countDown();

        MockHttpServletResponse secondResponse = second.get(10, TimeUnit.SECONDS);
        String body = secondResponse.getContentAsString(StandardCharsets.UTF_8);
        assertThat(secondResponse.getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(body, "$.data.status")).isEqualTo("RECEIVED");
        assertThat((String) JsonPath.read(body, "$.data.receivedBy")).isEqualTo("BR001");
        verify(inventoryClient, times(2)).receiveAtBranch("SO-ARV-0001", "WH-BR-001", "BR001", ITEMS);
        assertThat(savedRow("SO-ARV-0001"))
                .containsEntry("status", "RECEIVED")
                .containsEntry("received_by", "BR001");
        assertThat(savedReceivedQuantities("SO-ARV-0001")).containsExactly(3, 1);
    }

    @Test
    @DisplayName("같은 요청서에 도착 확인이 동시에 들어와도 지점 입고는 처음 수령자로만 요청하고, 늦은 요청은 성공하거나 이미 도착으로 409를 받는다")
    void receive_twiceAtOnce() throws Exception {
        CompletableFuture<Integer> first = CompletableFuture.supplyAsync(() -> receiveStatus(TestTokens.bearer("BRANCH_STAFF")));
        CompletableFuture<Integer> second = CompletableFuture.supplyAsync(() -> receiveStatus(otherStaff()));

        List<Integer> statuses = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        assertThat(statuses).contains(200).allMatch(status -> status == 200 || status == 409);
        Map<String, Object> row = savedRow("SO-ARV-0001");
        assertThat(row).containsEntry("status", "RECEIVED");
        String receivedBy = (String) row.get("received_by");
        verify(inventoryClient, never()).receiveAtBranch(anyString(), anyString(),
                argThat(performedBy -> !performedBy.equals(receivedBy)), anyList());
    }

    @Test
    @DisplayName("지점 입고 응답을 기다리는 사이 다른 직원이 도착 확인을 끝내고 앞 요청에 통신 오류가 나면, 앞 요청도 503이 아니라 도착한 상세를 받는다")
    void receive_unknownResultAfterOtherStaffReceived() throws Exception {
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
        }).given(inventoryClient).receiveAtBranch(anyString(), anyString(), anyString(), anyList());

        CompletableFuture<MockHttpServletResponse> first =
                CompletableFuture.supplyAsync(() -> receiveResponse(TestTokens.bearer("BRANCH_STAFF")));
        assertThat(firstCalled.await(10, TimeUnit.SECONDS)).isTrue();

        mockMvc.perform(post(URL + "/SO-ARV-0001/receive")
                        .header(HttpHeaders.AUTHORIZATION, otherStaff())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(AS_SHIPPED))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECEIVED"));
        secondDone.countDown();

        MockHttpServletResponse firstResponse = first.get(10, TimeUnit.SECONDS);
        String body = firstResponse.getContentAsString(StandardCharsets.UTF_8);
        assertThat(firstResponse.getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(body, "$.data.status")).isEqualTo("RECEIVED");
        assertThat((String) JsonPath.read(body, "$.data.receivedBy")).isEqualTo("BR001");
        verify(inventoryClient, times(2)).receiveAtBranch("SO-ARV-0001", "WH-BR-001", "BR001", ITEMS);
        assertThat(savedRow("SO-ARV-0001")).containsEntry("status", "RECEIVED");
    }

    private ResultActions receive(String soNumber, long version) throws Exception {
        return receive(soNumber, AS_SHIPPED.replace("\"version\": 0", "\"version\": " + version));
    }

    private ResultActions receive(String soNumber, String body) throws Exception {
        return mockMvc.perform(post(URL + "/" + soNumber + "/receive")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private MockHttpServletResponse receiveResponse(String authorization) {
        try {
            return mockMvc.perform(post(URL + "/SO-ARV-0001/receive")
                            .header(HttpHeaders.AUTHORIZATION, authorization)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(AS_SHIPPED))
                    .andReturn().getResponse();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private int receiveStatus(String authorization) {
        try {
            return mockMvc.perform(post(URL + "/SO-ARV-0001/receive")
                            .header(HttpHeaders.AUTHORIZATION, authorization)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(AS_SHIPPED))
                    .andReturn().getResponse().getStatus();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String otherStaff() {
        Map<String, Object> claims = TestTokens.claims("BRANCH_STAFF");
        claims.put("sub", "BR003");
        claims.put("name", "박지점");
        return "Bearer " + TestTokens.token(claims);
    }

    private Map<String, Object> savedRow(String soNumber) {
        return jdbcTemplate.queryForMap("select status, received_by, received_at from sales_orders where so_number = ?",
                soNumber);
    }

    private Long savedVersion(String soNumber) {
        return jdbcTemplate.queryForObject("select version from sales_orders where so_number = ?", Long.class, soNumber);
    }

    private List<Integer> savedReceivedQuantities(String soNumber) {
        return jdbcTemplate.queryForList("""
                select l.received_quantity from sales_order_lines l
                join sales_orders o on o.id = l.sales_order_id
                where o.so_number = ? order by l.line_no
                """, Integer.class, soNumber);
    }

    private void insertOrder(String soNumber, String branchCode, String status) {
        jdbcTemplate.update("""
                insert into sales_orders (so_number, branch_code, status, requested_by, requested_by_name,
                                          requested_at, requested_delivery_date, priority, total_quantity, total_amount,
                                          from_warehouse_code, reservation_id, shipped_by, shipped_by_name, shipped_at)
                values (?, ?, ?, 'BR001', '이상철', ?, ?, 'NORMAL', 4, 12800, 'WH-HQ-001', 7, 'HQ003', '최민수', ?)
                """, soNumber, branchCode, status, NOW, TODAY.plusDays(7), NOW);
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