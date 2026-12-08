package erp.sales.common.auth;

import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import erp.sales.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TokenClaimsParserTest {

    private final TokenClaimsParser parser = new TokenClaimsParser(JsonMapper.builder().build());

    @Test
    @DisplayName("액세스 토큰의 클레임으로 로그인 사용자를 만든다")
    void parse_accessToken() {
        AuthUser user = parser.parse(TestTokens.bearer("HQ_STAFF"));

        assertThat(user.employeeNumber()).isEqualTo("HQ002");
        assertThat(user.name()).isEqualTo("박철수");
        assertThat(user.role()).isEqualTo(Role.HQ_STAFF);
        assertThat(user.tenancyType()).isEqualTo("HQ");
        assertThat(user.tenancyCode()).isEqualTo("HQ");
    }

    @Test
    @DisplayName("지점 사용자는 소속 코드로 지점 창고 코드를 가진다")
    void parse_branchUser() {
        AuthUser user = parser.parse(TestTokens.bearer("BRANCH_STAFF"));

        assertThat(user.role()).isEqualTo(Role.BRANCH_STAFF);
        assertThat(user.tenancyType()).isEqualTo("BRANCH");
        assertThat(user.tenancyCode()).isEqualTo("WH-BR-001");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "HQ_STAFF",
            "Basic abc",
            "Bearer ",
            "Bearer a.b",
            "Bearer a.b.c.d",
            "Bearer a.!!!.c",
            "Bearer a.bm90LWpzb24.c"
    })
    @DisplayName("헤더가 없거나 토큰 형식이 잘못되면 UNAUTHORIZED")
    void parse_invalidHeader(String header) {
        assertUnauthorized(header);
    }

    @Test
    @DisplayName("리프레시 토큰이면 UNAUTHORIZED")
    void parse_refreshToken() {
        Map<String, Object> claims = TestTokens.claims("HQ_STAFF");
        claims.put("tokenType", "REFRESH");

        assertUnauthorized("Bearer " + TestTokens.token(claims));
    }

    @Test
    @DisplayName("모르는 역할이면 UNAUTHORIZED")
    void parse_unknownRole() {
        Map<String, Object> claims = TestTokens.claims("HQ_STAFF");
        claims.put("role", "SUPER_ADMIN");

        assertUnauthorized("Bearer " + TestTokens.token(claims));
    }

    @ParameterizedTest
    @ValueSource(strings = {"sub", "role", "tokenType"})
    @DisplayName("필수 클레임이 없으면 UNAUTHORIZED")
    void parse_missingClaim(String claim) {
        Map<String, Object> claims = TestTokens.claims("HQ_STAFF");
        claims.remove(claim);

        assertUnauthorized("Bearer " + TestTokens.token(claims));
    }

    private void assertUnauthorized(String header) {
        assertThatThrownBy(() -> parser.parse(header))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }
}