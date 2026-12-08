package erp.sales.common.auth;

import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Arrays;

// 컨트롤러가 실행되기 전에 토큰을 읽고 역할을 검사한다
// 401·403은 BusinessException으로 던져서 GlobalExceptionHandler가 공통 응답 형식으로 내보낸다
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    // 인증된 사용자를 요청에 담아 두는 이름 (컨트롤러에서 로그인 사용자를 꺼낼 때 사용)
    public static final String AUTH_USER = AuthInterceptor.class.getName() + ".AUTH_USER";

    // 생성자 주입
    private final TokenClaimsParser tokenClaimsParser;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // 컨트롤러 메서드가 아닌 요청(없는 경로, CORS 사전 요청 등)은 검사하지 않는다
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }

        // 토큰이 없거나 읽을 수 없으면 TokenClaimsParser가 401을 던진다
        AuthUser user = tokenClaimsParser.parse(request.getHeader(HttpHeaders.AUTHORIZATION));

        // 메서드(또는 그 메서드를 선언한 인터페이스)에 적힌 허용 역할과 비교한다
        RequireRoles requireRoles = handlerMethod.getMethodAnnotation(RequireRoles.class);
        if (requireRoles != null && !Arrays.asList(requireRoles.value()).contains(user.role())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        request.setAttribute(AUTH_USER, user);
        return true;
    }
}