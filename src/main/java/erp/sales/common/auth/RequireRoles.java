package erp.sales.common.auth;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

// API에 접근할 수 있는 역할 (AuthInterceptor가 요청마다 검사한다)
// 붙이지 않은 API는 역할과 상관없이 인증 정보만 있으면 통과한다
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequireRoles {

    Role[] value();
}