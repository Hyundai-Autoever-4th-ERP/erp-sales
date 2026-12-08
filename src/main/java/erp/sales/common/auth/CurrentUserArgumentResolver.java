package erp.sales.common.auth;

import erp.sales.common.error.BusinessException;
import erp.sales.common.error.ErrorCode;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

// @CurrentUser AuthUser 파라미터에 AuthInterceptor가 요청에 담아 둔 로그인 사용자를 넣는다
public class CurrentUserArgumentResolver implements HandlerMethodArgumentResolver {

    // @CurrentUser가 붙은 AuthUser 파라미터만 처리한다
    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CurrentUser.class)
                && AuthUser.class.isAssignableFrom(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        Object user = webRequest.getAttribute(AuthInterceptor.AUTH_USER, RequestAttributes.SCOPE_REQUEST);

        // 인터셉터를 거치지 않은 경로(/api/** 밖)에서 쓰면 사용자가 없다
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        return user;
    }
}