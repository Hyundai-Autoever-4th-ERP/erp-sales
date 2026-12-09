package erp.sales.support;

import erp.sales.common.auth.AuthUser;
import erp.sales.common.auth.CurrentUser;
import erp.sales.common.auth.RequireRoles;
import erp.sales.common.auth.Role;
import erp.sales.common.response.ApiResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/test")
public class TestApiController {

    @GetMapping("/me")
    public ApiResult<AuthUser> me(@CurrentUser AuthUser user) {
        return ApiResult.success(user);
    }

    @RequireRoles({Role.ADMIN, Role.HQ_MANAGER})
    @GetMapping("/hq-manager")
    public ApiResult<String> hqManagerOnly() {
        return ApiResult.success("ok");
    }

    @PostMapping("/echo")
    public ApiResult<String> echo(@Valid @RequestBody EchoRequest request) {
        return ApiResult.success(request.value());
    }

    @GetMapping("/unexpected")
    public ApiResult<Void> unexpected() {
        throw new IllegalStateException("테스트용 예상하지 못한 오류");
    }

    public record EchoRequest(@NotBlank String value) {
    }
}