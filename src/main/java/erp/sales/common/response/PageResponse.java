package erp.sales.common.response;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.data.domain.Page;

import java.util.List;

// 목록의 한 페이지
/*
ex) 발주 요청서가 100건이고 ?page=0&size=20으로 요청하면
content: 1 ~ 20번째 요청서 20건
totalElements: 100
totalPages: 5
*/
public record PageResponse<T>(
        @Schema(description = "현재 페이지의 항목 목록")
        List<T> content,
        @Schema(description = "현재 페이지 번호 (0부터 시작)", example = "0")
        int page,
        @Schema(description = "한 페이지 크기", example = "20")
        int size,
        @Schema(description = "전체 항목 수", example = "6")
        long totalElements,
        @Schema(description = "전체 페이지 수", example = "1")
        int totalPages
) {
    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}