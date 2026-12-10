package erp.sales.common.auth;

import erp.sales.support.TestTokens;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class AuthorizationIntegrationTest {

    @Autowired
    WebApplicationContext context;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    @DisplayName("토큰 없이 요청하면 401과 UNAUTHORIZED를 반환한다")
    void noToken() throws Exception {
        mockMvc.perform(get("/api/test/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @Test
    @DisplayName("리프레시 토큰으로 요청하면 401을 반환한다")
    void refreshToken() throws Exception {
        Map<String, Object> claims = TestTokens.claims("BRANCH_STAFF");
        claims.put("tokenType", "REFRESH");

        mockMvc.perform(get("/api/test/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestTokens.token(claims)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @Test
    @DisplayName("지점 사용자 토큰이면 소속 유형과 지점 창고 코드를 로그인 사용자로 받는다")
    void branchUser() throws Exception {
        mockMvc.perform(get("/api/test/me")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("BRANCH_STAFF")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.employeeNumber").value("BR001"))
                .andExpect(jsonPath("$.data.role").value("BRANCH_STAFF"))
                .andExpect(jsonPath("$.data.tenancyType").value("BRANCH"))
                .andExpect(jsonPath("$.data.tenancyCode").value("WH-BR-001"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "HQ_MANAGER"})
    @DisplayName("허용된 역할은 역할 제한 API를 사용할 수 있다")
    void allowedRole(String role) throws Exception {
        mockMvc.perform(get("/api/test/hq-manager")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(role)))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"HQ_STAFF", "BRANCH_MANAGER", "BRANCH_STAFF"})
    @DisplayName("허용되지 않은 역할은 403과 FORBIDDEN을 반환한다")
    void forbiddenRole(String role) throws Exception {
        mockMvc.perform(get("/api/test/hq-manager")
                        .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(role)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("헬스 체크는 토큰 없이 200을 반환한다")
    void healthWithoutToken() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }
}