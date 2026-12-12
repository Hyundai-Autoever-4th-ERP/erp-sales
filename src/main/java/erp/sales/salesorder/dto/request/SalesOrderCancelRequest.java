package erp.sales.salesorder.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 요청서 취소 요청
public record SalesOrderCancelRequest(
        @Schema(description = "취소 사유 (공백 불가, 200자 이하)", example = "중복 요청으로 취소")
        @NotBlank @Size(max = 200)
        String reason
) {
}