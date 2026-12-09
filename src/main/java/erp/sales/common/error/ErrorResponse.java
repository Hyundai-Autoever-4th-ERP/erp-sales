package erp.sales.common.error;

import io.swagger.v3.oas.annotations.media.Schema;

// 사용자에게 보낼 에러 응답의 모양
// 이 객체가 이런 JSON으로 바뀜 -> {"code": "INVALID_REQUEST", "message": "요청 값이 올바르지 않습니다."}
public record ErrorResponse(
        @Schema(description = "에러 코드 (프론트에서 분기할 때 사용)", example = "INVALID_REQUEST")
        String code,
        @Schema(description = "사용자에게 보여줄 메시지", example = "요청 값이 올바르지 않습니다.")
        String message
) {

    public static ErrorResponse of(ErrorCode errorCode) {
        return new ErrorResponse(errorCode.name(), errorCode.getMessage());
    }
}