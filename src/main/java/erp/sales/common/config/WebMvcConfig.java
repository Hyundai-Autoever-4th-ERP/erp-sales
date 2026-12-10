package erp.sales.common.config;

import erp.sales.common.auth.AuthInterceptor;
import erp.sales.common.auth.CurrentUser;
import erp.sales.common.auth.CurrentUserArgumentResolver;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

// Spring MVC 설정
@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    // @CurrentUser 파라미터는 서버가 채우는 값이라 Swagger 요청 파라미터에 보이지 않게 한다
    static {
        SpringDocUtils.getConfig().addAnnotationsToIgnore(CurrentUser.class);
    }

    // 생성자 주입
    private final AuthInterceptor authInterceptor;

    // 업무 API(/api/**)에만 인증·인가 검사를 건다 (헬스 체크 /actuator, Swagger 문서는 대상 밖)
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor).addPathPatterns("/api/**");
    }

    // @CurrentUser AuthUser 파라미터를 채우는 리졸버 등록
    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new CurrentUserArgumentResolver());
    }
}