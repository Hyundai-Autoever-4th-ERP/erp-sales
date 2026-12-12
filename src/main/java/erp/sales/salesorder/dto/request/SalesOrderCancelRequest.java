package erp.sales.salesorder.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// 요청서 취소 요청
public record SalesOrderCancelRequest(
        @Schema(description = "화면을 열 때 받은 요청서 버전 (상세 응답의 version, 서버 버전과 다르면 409)", example = "0")
        @NotNull
        Long version,
        @Schema(description = "취소 사유 (공백 불가, 200자 이하)", example = "중복 요청으로 취소")
        @NotBlank @Size(max = 200)
        String reason
) {
}