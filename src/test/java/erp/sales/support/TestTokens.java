package erp.sales.support;

import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

public final class TestTokens {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    private TestTokens() {
    }

    public static String bearer(String role) {
        return "Bearer " + token(claims(role));
    }

    public static Map<String, Object> claims(String role) {
        boolean branch = role.startsWith("BRANCH");
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("sub", branch ? "BR001" : "HQ002");
        claims.put("name", branch ? "이상철" : "박철수");
        claims.put("role", role);
        claims.put("tenancyType", branch ? "BRANCH" : "HQ");
        claims.put("tenancyCode", branch ? "WH-BR-001" : "HQ");
        claims.put("userStatus", "ACTIVE");
        claims.put("tokenType", "ACCESS");
        claims.put("iat", 1764720000);
        claims.put("exp", 1764723600);
        return claims;
    }

    public static String token(Map<String, Object> claims) {
        String header = encode("{\"alg\":\"HS256\",\"typ\":\"JWT\"}");
        String payload = encode(JSON.writeValueAsString(claims));
        return header + "." + payload + ".test-signature";
    }

    private static String encode(String json) {
        return ENCODER.encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}