package erp.sales.salesorder.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

// 요청서 도착 확인 요청
public record SalesOrderReceiveRequest(
        @Schema(description = "화면을 열 때 받은 요청서 버전 (상세 응답의 version, 서버 버전과 다르면 409)", example = "5")
        @NotNull
        Long version
) {
}