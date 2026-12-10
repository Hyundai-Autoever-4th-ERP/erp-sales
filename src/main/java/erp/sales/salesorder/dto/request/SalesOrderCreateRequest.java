package erp.sales.salesorder.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

// 요청서 작성 요청 (화면 SO-05). 요청 지점·요청자는 로그인 토큰에서 가져오므로 받지 않는다
public record SalesOrderCreateRequest(
        // 오늘 ~ 60일 이후 범위 검사는 도메인(SalesOrder)이 한다
        @Schema(description = "도착 희망일 (오늘 ~ 60일 이후, 한국 시간 기준)", example = "2026-12-16")
        @NotNull
        LocalDate requestedDeliveryDate,
        @Schema(description = "비고 (500자 이하)", example = "정비 대기 차량 2대", nullable = true)
        @Size(max = 500)
        String note,
        // 품목 하나하나도 null이면 안 된다 (@Valid는 null 항목을 건너뛰고 검사하지 않는다)
        @Schema(description = "품목 목록 (1~100개, 같은 SKU는 한 줄로)")
        @NotNull @Size(min = 1, max = 100)
        List<@NotNull @Valid SalesOrderLineRequest> lines
) {
}