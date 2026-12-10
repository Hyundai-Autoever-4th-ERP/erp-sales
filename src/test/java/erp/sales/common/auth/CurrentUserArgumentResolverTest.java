package erp.sales.common.auth;

import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CurrentUserArgumentResolverTest {

    private final CurrentUserArgumentResolver resolver = new CurrentUserArgumentResolver();

    @Test
    @DisplayName("@CurrentUser가 붙은 AuthUser 파라미터만 처리한다")
    void supportsParameter() throws Exception {
        assertThat(resolver.supportsParameter(parameter("withAnnotation"))).isTrue();
        assertThat(resolver.supportsParameter(parameter("withoutAnnotation"))).isFalse();
    }

    @Test
    @DisplayName("인터셉터가 요청에 담아 둔 로그인 사용자를 넣어 준다")
    void resolveArgument() throws Exception {
        AuthUser user = new AuthUser("HQ002", "박철수", Role.HQ_STAFF, "HQ", "HQ");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(AuthInterceptor.AUTH_USER, user);

        Object resolved = resolver.resolveArgument(
                parameter("withAnnotation"), null, new ServletWebRequest(request), null);

        assertThat(resolved).isEqualTo(user);
    }

    @Test
    @DisplayName("로그인 사용자가 없으면 UNAUTHORIZED")
    void resolveArgument_noUser() throws Exception {
        MethodParameter parameter = parameter("withAnnotation");
        ServletWebRequest webRequest = new ServletWebRequest(new MockHttpServletRequest());

        assertThatThrownBy(() -> resolver.resolveArgument(parameter, null, webRequest, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    private MethodParameter parameter(String methodName) throws Exception {
        return new MethodParameter(SampleController.class.getDeclaredMethod(methodName, AuthUser.class), 0);
    }

    static class SampleController {

        void withAnnotation(@CurrentUser AuthUser user) {
        }

        void withoutAnnotation(AuthUser user) {
        }
    }
}