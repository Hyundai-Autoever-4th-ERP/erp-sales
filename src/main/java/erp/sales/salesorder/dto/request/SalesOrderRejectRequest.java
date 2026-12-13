package erp.sales.salesorder.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 요청서 반려 요청
public record SalesOrderRejectRequest(
        @Schema(description = "반려 사유 (공백 불가, 200자 이하)", example = "본사 재고 부족으로 다음 주에 다시 요청해 주세요")
        @NotBlank @Size(max = 200)
        String reason
) {
}