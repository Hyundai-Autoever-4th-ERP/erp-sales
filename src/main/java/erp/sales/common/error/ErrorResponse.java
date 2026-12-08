package erp.sales.common.error;

import io.swagger.v3.oas.annotations.media.Schema;

// 사용자에게 보낼 에러 응답의 모양
// 이 객체가 이런 JSON으로 바뀜 -> {"code": "VENDOR_NOT_FOUND", "message": "공급사를 찾을 수 없습니다."}
public record ErrorResponse(
        @Schema(description = "에러 코드 (프론트에서 분기할 때 사용)", example = "VENDOR_NOT_FOUND")
        String code,
        @Schema(description = "사용자에게 보여줄 메시지", example = "공급사를 찾을 수 없습니다.")
        String message
) {

    public static ErrorResponse of(ErrorCode errorCode) {
        return new ErrorResponse(errorCode.name(), errorCode.getMessage());
    }
}