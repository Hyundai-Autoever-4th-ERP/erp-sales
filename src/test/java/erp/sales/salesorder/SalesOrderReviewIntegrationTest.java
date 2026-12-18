package erp.sales.salesorder;

import com.jayway.jsonpath.JsonPath;
import erp.sales.support.TestTokens;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class SalesOrderReviewIntegrationTest {

    static final String URL = "/api/v1/sales-orders";
    static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 9, 10, 30, 15);
    static final LocalDate TODAY = NOW.toLocalDate();

    @Autowired
    WebApplicationContext context;

    @Autowired
    JdbcTemplate jdbcTemplate;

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
    @DisplayName("본사 매니저가 반려하면 REJECTED가 되고 반려자·시각·사유가 남는다")
    void reject() throws Exception {
        String soNumber = createRequested();

        reject(soNumber, "본사 재고 부족")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.rejectedBy").value("HQ002"))
                .andExpect(jsonPath("$.data.rejectedByName").value("박철수"))
                .andExpect(jsonPath("$.data.rejectedAt").value(NOW.toString()))
                .andExpect(jsonPath("$.data.rejectReason").value("본사 재고 부족"))
                .andExpect(jsonPath("$.data.approvedBy").doesNotExist());
    }

    @ParameterizedTest
    @ValueSource(strings = {"HQ_STAFF", "BRANCH_MANAGER", "BRANCH_STAFF"})
    @DisplayName("관리자·본사 매니저가 아니면 승인·반려할 수 없어 403이고 상태는 그대로다")
    void approveAndReject_forbidden(String role) throws Exception {
        String soNumber = createRequested();

        mockMvc.perform(post(URL + "/" + soNumber + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(role)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
        mockMvc.perform(post(URL + "/" + soNumber + "/reject")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(role))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "반려"}"""))
                .andExpect(status().isForbidden());

        mockMvc.perform(get(URL + "/" + soNumber))
                .andExpect(jsonPath("$.data.status").value("REQUESTED"));
    }

    @Test
    @DisplayName("관리자도 승인 대기 요청서를 반려할 수 있다")
    void reject_byAdmin() throws Exception {
        String soNumber = createRequested();

        mockMvc.perform(post(URL + "/" + soNumber + "/reject")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "중복 요청"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.rejectReason").value("중복 요청"));
    }

    @Test
    @DisplayName("임시저장 요청서는 본사에 보이지 않아 반려하면 404를 반환한다")
    void reject_draft() throws Exception {
        String soNumber = createAndReadSoNumber(URL + "/drafts");

        reject(soNumber, "반려")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("SALES_ORDER_NOT_FOUND"));
    }

    @Test
    @DisplayName("반려하면 지점 사용자도 상세에서 반려자와 사유를 볼 수 있다")
    void reject_visibleToBranch() throws Exception {
        String soNumber = createRequested();
        reject(soNumber, "본사 재고 부족").andExpect(status().isOk());

        mockMvc.perform(get(URL + "/" + soNumber))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.rejectedByName").value("박철수"))
                .andExpect(jsonPath("$.data.rejectReason").value("본사 재고 부족"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            """
            {"reason": ""}""",
            """
            {"reason": "   "}"""
    })
    @DisplayName("반려 사유가 없거나 비어 있으면 400이고 상태는 그대로다")
    void reject_invalidReason(String content) throws Exception {
        String soNumber = createRequested();

        mockMvc.perform(post(URL + "/" + soNumber + "/reject")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(content))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));

        mockMvc.perform(get(URL + "/" + soNumber))
                .andExpect(jsonPath("$.data.status").value("REQUESTED"));
    }

    @Test
    @DisplayName("반려 사유가 200자를 넘으면 400을 반환한다")
    void reject_tooLongReason() throws Exception {
        String soNumber = createRequested();

        reject(soNumber, "가".repeat(201))
                .andExpect(status().isBadRequest());
    }

    private String createRequested() throws Exception {
        return createAndReadSoNumber(URL);
    }

    private String createAndReadSoNumber(String url) throws Exception {
        String response = mockMvc.perform(post(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"requestedDeliveryDate": "%s", "note": "정비 대기 차량 2대",
                                 "lines": [{"sku": "OIL-FLT-001", "quantity": 1}]}"""
                                .formatted(TODAY.plusDays(7))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.soNumber");
    }

    private ResultActions reject(String soNumber, String reason) throws Exception {
        return mockMvc.perform(post(URL + "/" + soNumber + "/reject")
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("HQ_MANAGER"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"reason": "%s"}""".formatted(reason)));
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