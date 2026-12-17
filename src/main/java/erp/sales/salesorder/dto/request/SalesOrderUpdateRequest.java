package erp.sales.salesorder.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

// 초안 수정 요청 (화면 SO-05). 보낸 필드만 바뀌고, 보내지 않은(null) 필드는 그대로
public record SalesOrderUpdateRequest(
        @Schema(description = "화면을 열 때 받은 요청서 버전 (상세 응답의 version, 서버 버전과 다르면 409)", example = "0")
        @NotNull
        Long version,
        @Schema(description = "도착 희망일 (오늘 ~ 60일 이후, 보내지 않으면 그대로)", example = "2026-12-18", nullable = true)
        LocalDate requestedDeliveryDate,
        @Schema(description = "비고 (500자 이하, 빈 문자열이면 삭제, 보내지 않으면 그대로)", example = "수량 조정", nullable = true)
        @Size(max = 500)
        String note,
        // 품목 하나하나도 null이면 안 된다 (@Valid는 null 항목을 건너뛰고 검사하지 않는다)
        @Schema(description = "품목 목록 (보내면 전체 교체, 1~100개, 같은 SKU는 한 줄로. 보내지 않으면 그대로)", nullable = true)
        @Size(min = 1, max = 100)
        List<@NotNull @Valid SalesOrderLineRequest> lines
) {

    // 바꿀 값이 하나라도 있는지 (모두 null이면 400)
    public boolean hasChanges() {
        return requestedDeliveryDate != null || note != null || lines != null;
    }
}