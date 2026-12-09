package erp.sales.common.config;

import erp.sales.common.auth.RequireRoles;
import erp.sales.common.error.ErrorCode;
import erp.sales.common.response.ApiResult;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.LinkedHashMap;
import java.util.Map;

// Swagger(OpenAPI) 문서 설정
@Configuration
public class OpenApiConfig {

    private static final String BEARER_AUTH = "bearerAuth";

    // Authorize 버튼: 액세스 토큰을 한 번 넣으면 모든 요청의 Authorization 헤더에 붙는다
    @Bean
    public OpenAPI openAPI() {
        Components components = new Components().addSecuritySchemes(BEARER_AUTH, new SecurityScheme()
                .type(SecurityScheme.Type.HTTP)
                .scheme("bearer")
                .bearerFormat("JWT")
                .description("Auth 서비스 로그인으로 받은 액세스 토큰"));
        // 401·403 응답 문서가 가리키는 공통 응답 스키마 (API가 없어도 문서에 있도록 직접 등록)
        ModelConverters.getInstance(true).read(ApiResult.class).forEach(components::addSchemas);

        return new OpenAPI()
                .components(components)
                .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
    }

    // 모든 API에 401, 허용 역할이 정해진 API(@RequireRoles)에 403 응답 문서를 붙인다
    @Bean
    public OperationCustomizer authErrorResponses() {
        return (operation, handlerMethod) -> {
            operation.getResponses().addApiResponse("401",
                    errorResponse("인증 정보가 없거나 올바르지 않음 (토큰 없음, 형식 오류, 리프레시 토큰)", ErrorCode.UNAUTHORIZED));
            if (handlerMethod.hasMethodAnnotation(RequireRoles.class)) {
                operation.getResponses().addApiResponse("403",
                        errorResponse("허용되지 않은 역할", ErrorCode.FORBIDDEN));
            }
            return operation;
        };
    }

    // 공통 응답 형식의 실패 예시를 담은 응답 문서
    private ApiResponse errorResponse(String description, ErrorCode errorCode) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", errorCode.name());
        error.put("message", errorCode.getMessage());

        Map<String, Object> example = new LinkedHashMap<>();
        example.put("success", false);
        example.put("data", null);
        example.put("error", error);

        return new ApiResponse()
                .description(description)
                .content(new Content().addMediaType("application/json", new MediaType()
                        .schema(new Schema<>().$ref("#/components/schemas/ApiResult"))
                        .example(example)));
    }
}