package erp.sales.common.auth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Base64;

// Authorization 헤더의 액세스 토큰에서 로그인 사용자 정보를 꺼낸다
// 서명·만료 검증은 API Gateway가 한 번 하고, 이 서비스는 Gateway가 넘겨준 토큰의 클레임만 읽는다
@Component
@RequiredArgsConstructor
public class TokenClaimsParser {

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String ACCESS_TOKEN = "ACCESS";

    // 생성자 주입 (Spring Boot가 자동으로 만든 JSON 변환기)
    private final JsonMapper jsonMapper;

    public AuthUser parse(String authorizationHeader) {
        // "Bearer {토큰}" 형식이 아니면 로그인하지 않은 요청
        if (authorizationHeader == null || !authorizationHeader.startsWith(BEARER_PREFIX)) {
            throw unauthorized();
        }

        // 토큰 = header.payload.signature (점으로 구분된 세 부분)
        String[] parts = authorizationHeader.substring(BEARER_PREFIX.length()).trim().split("\\.");
        if (parts.length != 3) {
            throw unauthorized();
        }

        Claims claims = readClaims(parts[1]);

        // 리프레시 토큰은 API 호출에 쓸 수 없다
        if (!ACCESS_TOKEN.equals(claims.tokenType())) {
            throw unauthorized();
        }
        // 사번과 역할이 없으면 누구인지, 무엇을 할 수 있는지 알 수 없다
        if (isBlank(claims.sub()) || isBlank(claims.role())) {
            throw unauthorized();
        }

        return new AuthUser(claims.sub(), claims.name(), toRole(claims.role()),
                claims.tenancyType(), claims.tenancyCode());
    }

    // 가운데 payload는 클레임 JSON을 Base64URL로 인코딩한 값
    private Claims readClaims(String payload) {
        try {
            Claims claims = jsonMapper.readValue(Base64.getUrlDecoder().decode(payload), Claims.class);
            if (claims == null) {
                throw unauthorized();
            }
            return claims;
        } catch (IllegalArgumentException | JacksonException e) {
            // Base64가 아니거나 JSON이 아니면
            throw unauthorized();
        }
    }

    // 모르는 역할 이름이면 잘못된 토큰으로 본다
    private Role toRole(String role) {
        try {
            return Role.valueOf(role);
        } catch (IllegalArgumentException e) {
            throw unauthorized();
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private BusinessException unauthorized() {
        return new BusinessException(ErrorCode.UNAUTHORIZED);
    }

    // 토큰에서 읽을 클레임 (iat, exp, userStatus 등 나머지는 무시)
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Claims(String sub, String name, String role, String tenancyType, String tenancyCode, String tokenType) {
    }
}