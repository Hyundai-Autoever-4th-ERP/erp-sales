package erp.sales.common.response;

import erp.sales.common.error.ErrorCode;
import erp.sales.common.error.ErrorResponse;
import io.swagger.v3.oas.annotations.media.Schema;

// 모든 API 응답의 공통 모양 (팀 공통 형식)
// 성공 -> {"success": true, "data": {...}, "error": null}
// 실패 -> {"success": false, "data": null, "error": {"code": "INVALID_REQUEST", "message": "요청 값이 올바르지 않습니다."}}
public record ApiResult<T>(
        @Schema(description = "요청 성공 여부", example = "true")
        boolean success,
        @Schema(description = "성공 시 응답 데이터 (실패 시 null)")
        T data,
        @Schema(description = "실패 시 에러 정보 (성공 시 null)")
        ErrorResponse error
) {

    public static <T> ApiResult<T> success(T data) {
        return new ApiResult<>(true, data, null);
    }

    public static ApiResult<Void> failure(ErrorCode errorCode) {
        return new ApiResult<>(false, null, ErrorResponse.of(errorCode));
    }
}