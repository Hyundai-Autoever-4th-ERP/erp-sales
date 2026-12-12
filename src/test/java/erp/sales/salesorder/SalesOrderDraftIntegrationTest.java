package erp.sales.salesorder;

import com.jayway.jsonpath.JsonPath;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class SalesOrderDraftIntegrationTest {

    static final String URL = "/api/v1/sales-orders";
    static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 9, 10, 30, 15);
    static final LocalDate TODAY = NOW.toLocalDate();

    @Autowired
    WebApplicationContext context;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    EntityManager entityManager;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("BRANCH_STAFF")))
                .build();
        jdbcTemplate.update("delete from sales_order_lines");
        jdbcTemplate.update("delete from sales_orders");
    }

    @Test
    @DisplayName("임시저장하면 201과 Location, DRAFT 상태의 상세를 반환한다")
    void draft_create() throws Exception {
        mockMvc.perform(post(URL + "/drafts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("""
                                [{"sku": "OIL-FLT-001", "quantity": 10, "priority": "URGENT"}, {"sku": "BRK-PAD-FR-001", "quantity": 2}]""")))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", URL + "/SO-2026-0001"))
                .andExpect(jsonPath("$.data.soNumber").value("SO-2026-0001"))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.branchCode").value("WH-BR-001"))
                .andExpect(jsonPath("$.data.requestedBy").value("BR001"))
                .andExpect(jsonPath("$.data.requestedByName").value("이상철"))
                .andExpect(jsonPath("$.data.requestedAt").value(NOW.toString()))
                .andExpect(jsonPath("$.data.urgent").value(true))
                .andExpect(jsonPath("$.data.totalAmount").value(109000.0))
                .andExpect(jsonPath("$.data.version").isNumber())
                .andExpect(jsonPath("$.data.lines.length()").value(2))
                .andExpect(jsonPath("$.data.cancelledBy").doesNotExist());
    }

    @ParameterizedTest
    @ValueSource(strings = {"HQ_MANAGER", "HQ_STAFF", "ADMIN"})
    @DisplayName("본사 사용자는 임시저장할 수 없어 403을 반환한다")
    void draft_forbiddenForHq(String role) throws Exception {
        mockMvc.perform(post(URL + "/drafts")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(role))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(oneLine("OIL-FLT-001"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/drafts"})
    @DisplayName("지점 사용자인데 토큰에 지점 코드가 없으면 작성·임시저장 모두 403이고 저장되지 않는다")
    void create_branchWithoutTenancyCode(String path) throws Exception {
        Map<String, Object> claims = TestTokens.claims("BRANCH_STAFF");
        claims.remove("tenancyCode");

        mockMvc.perform(post(URL + path)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token(claims))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(oneLine("OIL-FLT-001"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));

        assertThat(jdbcTemplate.queryForObject("select count(*) from sales_orders", Long.class)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/drafts"})
    @DisplayName("지점 사용자인데 토큰의 지점 코드가 비어 있으면 작성·임시저장 모두 403이고 저장되지 않는다")
    void create_branchWithBlankTenancyCode(String path) throws Exception {
        mockMvc.perform(post(URL + path)
                        .header(HttpHeaders.AUTHORIZATION, branch("  "))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(oneLine("OIL-FLT-001"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));

        assertThat(jdbcTemplate.queryForObject("select count(*) from sales_orders", Long.class)).isZero();
    }

    @Test
    @DisplayName("초안 수정으로 품목을 바꾸면 기존 SKU는 저장된 단가를 유지하고 새 SKU만 지금 단가를 가져온다")
    void update_replaceLines() throws Exception {
        String soNumber = createDraft("""
                [{"sku": "OIL-FLT-001", "quantity": 10, "priority": "URGENT"}, {"sku": "BRK-PAD-FR-001", "quantity": 2}]""");
        jdbcTemplate.update("update sales_order_lines set unit_price_snapshot = 40000 where sku = 'BRK-PAD-FR-001'");
        entityManager.clear();

        mockMvc.perform(patch(URL + "/" + soNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": %d, "lines": [{"sku": "BRK-PAD-FR-001", "quantity": 3}, {"sku": "BAT-12V-60", "quantity": 1}]}"""
                                .formatted(version(soNumber))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.urgent").value(false))
                .andExpect(jsonPath("$.data.lines.length()").value(2))
                .andExpect(jsonPath("$.data.lines[0].lineNo").value(1))
                .andExpect(jsonPath("$.data.lines[0].sku").value("BRK-PAD-FR-001"))
                .andExpect(jsonPath("$.data.lines[0].unitPrice").value(40000.0))
                .andExpect(jsonPath("$.data.lines[0].quantity").value(3))
                .andExpect(jsonPath("$.data.lines[1].lineNo").value(2))
                .andExpect(jsonPath("$.data.lines[1].sku").value("BAT-12V-60"))
                .andExpect(jsonPath("$.data.lines[1].unitPrice").value(95000.0))
                .andExpect(jsonPath("$.data.totalQuantity").doesNotExist())
                .andExpect(jsonPath("$.data.totalAmount").value(215000.0))
                .andExpect(jsonPath("$.data.note").value("정비 대기 차량 2대"));

        entityManager.flush();
        assertThat(savedLines(soNumber)).extracting(row -> row.get("sku"))
                .containsExactly("BRK-PAD-FR-001", "BAT-12V-60");
    }

    @Test
    @DisplayName("초안 수정으로 품목을 줄이면 남는 라인이 지워진다")
    void update_removeLines() throws Exception {
        String soNumber = createDraft("""
                [{"sku": "OIL-FLT-001", "quantity": 1}, {"sku": "AIR-FLT-002", "quantity": 1}]""");

        mockMvc.perform(patch(URL + "/" + soNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": %d, "lines": [{"sku": "AIR-FLT-002", "quantity": 4}]}""".formatted(version(soNumber))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lines.length()").value(1))
                .andExpect(jsonPath("$.data.totalQuantity").value(4));

        entityManager.flush();
        assertThat(savedLines(soNumber)).extracting(row -> row.get("sku")).containsExactly("AIR-FLT-002");
    }

    @Test
    @DisplayName("초안 수정에서 도착 희망일·비고만 보내면 품목은 그대로이고, 빈 비고는 지운다")
    void update_headerOnly() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));

        mockMvc.perform(patch(URL + "/" + soNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": %d, "requestedDeliveryDate": "%s", "note": ""}"""
                                .formatted(version(soNumber), TODAY.plusDays(10))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.requestedDeliveryDate").value(TODAY.plusDays(10).toString()))
                .andExpect(jsonPath("$.data.note").doesNotExist())
                .andExpect(jsonPath("$.data.lines.length()").value(1));
    }

    @Test
    @DisplayName("도착 희망일이 지난 초안도 비고만 수정하면 200이고, 그대로 제출하면 400을 반환한다")
    void update_noteOnlyWhenDeliveryDatePassed() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));
        jdbcTemplate.update("update sales_orders set requested_delivery_date = ? where so_number = ?",
                TODAY.minusDays(1), soNumber);
        entityManager.clear();

        mockMvc.perform(patch(URL + "/" + soNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": %d, "note": "비고만 수정"}""".formatted(version(soNumber))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.note").value("비고만 수정"))
                .andExpect(jsonPath("$.data.requestedDeliveryDate").value(TODAY.minusDays(1).toString()));

        submit(soNumber, version(soNumber))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("응답의 새 버전으로 이어서 수정할 수 있다")
    void update_chainWithResponseVersion() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));

        String first = mockMvc.perform(patch(URL + "/" + soNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": %d, "note": "첫 번째 저장"}""".formatted(version(soNumber))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long firstVersion = readVersion(first);

        mockMvc.perform(patch(URL + "/" + soNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": %d, "lines": [{"sku": "OIL-FLT-001", "quantity": 1, "priority": "URGENT"}]}"""
                                .formatted(firstVersion)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.urgent").value(true));

        assertThat(firstVersion).isNotEqualTo(version(soNumber));
    }

    @Test
    @DisplayName("다른 직원이 먼저 저장한 뒤 이전 화면의 버전으로 저장하면 409이고, 먼저 저장한 품목은 그대로 남는다")
    void update_staleVersion() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));
        long openedVersion = version(soNumber);

        mockMvc.perform(patch(URL + "/" + soNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": %d, "lines": [{"sku": "OIL-FLT-001", "quantity": 1}, {"sku": "BAT-12V-60", "quantity": 2}]}"""
                                .formatted(openedVersion)))
                .andExpect(status().isOk());

        mockMvc.perform(patch(URL + "/" + soNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": %d, "lines": [{"sku": "OIL-FLT-001", "quantity": 5}]}""".formatted(openedVersion)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CONCURRENT_MODIFICATION"));

        mockMvc.perform(get(URL + "/" + soNumber))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lines.length()").value(2))
                .andExpect(jsonPath("$.data.lines[0].quantity").value(1))
                .andExpect(jsonPath("$.data.lines[1].sku").value("BAT-12V-60"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            """
            {"note": "버전 없음"}""",
            """
            {"version": 0}""",
            """
            {"version": 0, "lines": []}""",
            """
            {"version": 0, "requestedDeliveryDate": "2026-12-08"}""",
            """
            {"version": 0, "requestedDeliveryDate": "2027-02-08"}""",
            """
            {"version": 0, "lines": [{"sku": "OIL-FLT-001", "quantity": 1}, {"sku": "OIL-FLT-001", "quantity": 2}]}""",
            """
            {"version": 0, "lines": [{"sku": "OIL-FLT-001", "quantity": 0}]}"""
    })
    @DisplayName("잘못된 초안 수정 요청이면 400을 반환한다")
    void update_invalidRequest(String content) throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));

        mockMvc.perform(patch(URL + "/" + soNumber).contentType(MediaType.APPLICATION_JSON).content(content))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("제출된 요청서는 없는 SKU를 보내도 409를 반환한다")
    void update_notDraft() throws Exception {
        String soNumber = createRequested(oneLine("OIL-FLT-001"));

        mockMvc.perform(patch(URL + "/" + soNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": %d, "lines": [{"sku": "NO-SUCH-SKU", "quantity": 1}]}""".formatted(version(soNumber))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_INVALID_STATUS"));
    }

    @Test
    @DisplayName("다른 지점의 초안은 수정할 수 없어 404를 반환한다")
    void update_otherBranch() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));

        mockMvc.perform(patch(URL + "/" + soNumber)
                        .header(HttpHeaders.AUTHORIZATION, branch("WH-BR-002"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": 0, "note": "남의 요청서"}"""))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_NOT_FOUND"));
    }

    @Test
    @DisplayName("초안 수정에서 새로 넣은 SKU가 없으면 404를 반환한다")
    void update_itemNotFound() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));

        mockMvc.perform(patch(URL + "/" + soNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": %d, "lines": [{"sku": "NO-SUCH-SKU", "quantity": 1}]}""".formatted(version(soNumber))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("ITEM_NOT_FOUND"));
    }

    @Test
    @DisplayName("초안 수정에서 새로 넣은 SKU가 거래 중단이면 409를 반환한다")
    void update_itemInactive() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));

        mockMvc.perform(patch(URL + "/" + soNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": %d, "lines": [{"sku": "WPR-BLD-22", "quantity": 1}]}""".formatted(version(soNumber))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ITEM_INACTIVE"));
    }

    @Test
    @DisplayName("본사 사용자는 초안을 수정할 수 없어 403을 반환한다")
    void update_forbiddenForHq() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));

        mockMvc.perform(patch(URL + "/" + soNumber)
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": 0, "note": "본사 수정"}"""))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("초안을 제출하면 REQUESTED가 된다")
    void submit() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));

        submit(soNumber, version(soNumber))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REQUESTED"))
                .andExpect(jsonPath("$.data.requestedAt").value(NOW.toString()));
    }

    @Test
    @DisplayName("이미 제출한 요청서를 최신 버전으로 다시 제출하면 409 상태 오류를 반환한다")
    void submit_twice() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));
        String response = submit(soNumber, version(soNumber))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        submit(soNumber, readVersion(response))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_INVALID_STATUS"));
    }

    @Test
    @DisplayName("화면을 연 뒤 다른 직원이 초안을 바꿨으면 이전 버전으로 제출할 수 없어 409를 반환한다")
    void submit_staleVersion() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));
        long openedVersion = version(soNumber);
        mockMvc.perform(patch(URL + "/" + soNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": %d, "lines": [{"sku": "OIL-FLT-001", "quantity": 100}]}""".formatted(openedVersion)))
                .andExpect(status().isOk());

        submit(soNumber, openedVersion)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CONCURRENT_MODIFICATION"));
        mockMvc.perform(get(URL + "/" + soNumber))
                .andExpect(jsonPath("$.data.status").value("DRAFT"));
    }

    @Test
    @DisplayName("버전 없이 제출하면 400을 반환한다")
    void submit_missingVersion() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));

        mockMvc.perform(post(URL + "/" + soNumber + "/submit").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("다른 지점의 초안은 제출할 수 없어 404를 반환한다")
    void submit_otherBranch() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));

        mockMvc.perform(post(URL + "/" + soNumber + "/submit")
                        .header(HttpHeaders.AUTHORIZATION, branch("WH-BR-002"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": 0}"""))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("없는 요청서를 제출하면 404를 반환한다")
    void submit_notFound() throws Exception {
        submit("SO-2026-9999", 0)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_NOT_FOUND"));
    }

    @Test
    @DisplayName("초안을 취소하면 CANCELLED가 되고 취소자·시각·사유가 남는다")
    void cancel_draft() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));

        cancel(soNumber, version(soNumber), "중복 요청")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelledBy").value("BR001"))
                .andExpect(jsonPath("$.data.cancelledByName").value("이상철"))
                .andExpect(jsonPath("$.data.cancelledAt").value(NOW.toString()))
                .andExpect(jsonPath("$.data.cancelReason").value("중복 요청"));
    }

    @Test
    @DisplayName("승인 대기 요청서도 취소할 수 있다")
    void cancel_requested() throws Exception {
        String soNumber = createRequested(oneLine("OIL-FLT-001"));

        cancel(soNumber, version(soNumber), "재고 확보")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            """
            {"version": 0}""",
            """
            {"version": 0, "reason": ""}""",
            """
            {"version": 0, "reason": "   "}""",
            """
            {"reason": "버전 없음"}"""
    })
    @DisplayName("취소 사유나 버전이 없거나 사유가 비어 있으면 400을 반환한다")
    void cancel_invalidRequest(String content) throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));

        mockMvc.perform(post(URL + "/" + soNumber + "/cancel").contentType(MediaType.APPLICATION_JSON).content(content))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("취소 사유가 200자를 넘으면 400을 반환한다")
    void cancel_tooLongReason() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));

        cancel(soNumber, version(soNumber), "가".repeat(201))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("이미 취소한 요청서를 최신 버전으로 다시 취소하면 409 상태 오류를 반환한다")
    void cancel_twice() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));
        String response = cancel(soNumber, version(soNumber), "중복 요청")
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        cancel(soNumber, readVersion(response), "다시 취소")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_INVALID_STATUS"));
    }

    @Test
    @DisplayName("화면을 연 뒤 다른 직원이 초안을 바꿨으면 이전 버전으로 취소할 수 없어 409를 반환한다")
    void cancel_staleVersion() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));
        long openedVersion = version(soNumber);
        mockMvc.perform(patch(URL + "/" + soNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": %d, "note": "곧 제출"}""".formatted(openedVersion)))
                .andExpect(status().isOk());

        cancel(soNumber, openedVersion, "필요 없음")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CONCURRENT_MODIFICATION"));
        mockMvc.perform(get(URL + "/" + soNumber))
                .andExpect(jsonPath("$.data.status").value("DRAFT"));
    }

    @Test
    @DisplayName("본사 사용자는 요청서를 취소할 수 없어 403을 반환한다")
    void cancel_forbiddenForHq() throws Exception {
        String soNumber = createRequested(oneLine("OIL-FLT-001"));

        mockMvc.perform(post(URL + "/" + soNumber + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": 0, "reason": "본사 취소"}"""))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("본사는 임시저장 요청서 상세를 볼 수 없어 404이고, 같은 지점 사용자는 볼 수 있다")
    void detail_draftOnlyForBranch() throws Exception {
        String soNumber = createDraft(oneLine("OIL-FLT-001"));

        mockMvc.perform(get(URL + "/" + soNumber).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_STAFF")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(URL + "/" + soNumber))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.version").isNumber());
    }

    private String createDraft(String lines) throws Exception {
        return createAndReadSoNumber(URL + "/drafts", lines);
    }

    private String createRequested(String lines) throws Exception {
        return createAndReadSoNumber(URL, lines);
    }

    private String createAndReadSoNumber(String url, String lines) throws Exception {
        String response = mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body(lines)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.soNumber");
    }

    private long version(String soNumber) throws Exception {
        String response = mockMvc.perform(get(URL + "/" + soNumber))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return readVersion(response);
    }

    private static long readVersion(String response) {
        Number version = JsonPath.read(response, "$.data.version");
        return version.longValue();
    }

    private ResultActions submit(String soNumber, long version) throws Exception {
        return mockMvc.perform(post(URL + "/" + soNumber + "/submit")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"version": %d}""".formatted(version)));
    }

    private ResultActions cancel(String soNumber, long version, String reason)
            throws Exception {
        return mockMvc.perform(post(URL + "/" + soNumber + "/cancel")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"version": %d, "reason": "%s"}""".formatted(version, reason)));
    }

    private List<Map<String, Object>> savedLines(String soNumber) {
        return jdbcTemplate.queryForList("""
                select line_no, sku, quantity
                from sales_order_lines
                where sales_order_id = (select id from sales_orders where so_number = ?)
                order by line_no
                """, soNumber);
    }

    private static String body(String lines) {
        return """
                {"requestedDeliveryDate": "%s", "note": "정비 대기 차량 2대", "lines": %s}
                """.formatted(TODAY.plusDays(7), lines);
    }

    private static String oneLine(String sku) {
        return """
                [{"sku": "%s", "quantity": 1}]""".formatted(sku);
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
