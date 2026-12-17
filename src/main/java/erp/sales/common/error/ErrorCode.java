package erp.sales.common.error;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

// 생성자
@RequiredArgsConstructor
@Getter
public enum ErrorCode {

    // 상수 선언: 상수 하나 = 객체 하나 (HTTP 상태 코드 + 에러 메시지)
    // 예) INVALID_REQUEST = 400(BAD_REQUEST) + "요청 값이 올바르지 않습니다."

    // 공통
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "요청 값이 올바르지 않습니다."),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "요청한 경로를 찾을 수 없습니다."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 HTTP 메서드입니다."),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 요청 형식입니다. Content-Type을 application/json으로 보내 주세요."),
    CONCURRENT_MODIFICATION(HttpStatus.CONFLICT, "다른 사용자가 먼저 수정했습니다. 새로고침 후 다시 시도해 주세요."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다."),

    // 인증·인가
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "접근 권한이 없습니다."),

    // 부품
    ITEM_NOT_FOUND(HttpStatus.NOT_FOUND, "부품을 찾을 수 없습니다."),
    ITEM_INACTIVE(HttpStatus.CONFLICT, "거래가 중단된 부품입니다."),
    ITEM_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "부품 정보를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요."),

    // 재고 (Inventory)
    INVENTORY_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "재고 처리 결과를 확인하지 못했습니다. 잠시 후 다시 시도해 주세요."),
    INVALID_SUPPLY_WAREHOUSE(HttpStatus.CONFLICT, "지점 창고나 공급 본사 창고가 사용 중이 아니어서 처리할 수 없습니다."),
    SALES_ORDER_INSUFFICIENT_STOCK(HttpStatus.CONFLICT, "본사 창고의 가용 재고가 부족합니다."),
    SALES_ORDER_RESERVATION_RELEASED(HttpStatus.CONFLICT, "이 요청서의 재고 예약이 이미 해제되어 승인할 수 없습니다. 반려해 주세요."),
    SALES_ORDER_ARRIVAL_REJECTED(HttpStatus.CONFLICT, "출고 기록과 맞지 않아 지점 재고에 반영하지 못했습니다. 도착 수량을 확인해 다시 도착 확인하거나 관리자에게 문의해 주세요."),
    SALES_ORDER_RESERVATION_INVALID(HttpStatus.CONFLICT, "재고 예약을 찾을 수 없거나 해제되어 출고할 수 없습니다. 관리자에게 문의해 주세요."),

    // 발주 요청서
    SALES_ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "발주 요청서를 찾을 수 없습니다."),
    SALES_ORDER_INVALID_STATUS(HttpStatus.CONFLICT, "현재 요청서 상태에서는 할 수 없는 작업입니다."),
    SALES_ORDER_APPROVING(HttpStatus.CONFLICT, "승인 처리 중인 요청서는 취소하거나 반려할 수 없습니다. 승인을 다시 진행해 주세요."),
    SALES_ORDER_STILL_APPROVING(HttpStatus.CONFLICT, "재고가 부족하거나 창고를 쓸 수 없어 승인하지 못했습니다. 같은 요청서의 다른 승인 요청이 아직 처리 중이거나 결과를 알 수 없어 승인 처리 중으로 남겨 두었습니다. 잠시 후 상태를 확인하고, 승인 처리 중이면 재고가 채워진 뒤 다시 승인해 주세요."),
    SALES_ORDER_ARRIVAL_MISMATCH(HttpStatus.CONFLICT, "처음 도착 확인한 수량·차이 사유·메모와 다릅니다. 처음과 같은 내용으로 다시 확인하거나 처음 확인한 직원에게 문의해 주세요."),
    SALES_ORDER_NUMBER_CONFLICT(HttpStatus.CONFLICT, "다른 요청서와 요청 번호가 겹쳤습니다. 다시 시도해 주세요.");

    // 필드
    private final HttpStatus status;
    private final String message;
}