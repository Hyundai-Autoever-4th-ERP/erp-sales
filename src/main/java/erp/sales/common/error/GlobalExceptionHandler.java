package erp.sales.common.error;

import erp.sales.common.response.ApiResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

// 모든 컨트롤러에 공통으로 적용되는 예외 처리기
// 예외 타입과 가장 가까운 핸들러가 선택되고, 어디에도 맞지 않으면 마지막 Exception 핸들러가 받는다
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    // BusinessException이 오면 이 메서드가 처리한다
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResult<Void>> handleBusiness(BusinessException e) {
        // 예외에 실려 온 ErrorCode로 응답
        return toResponse(e.getErrorCode());
    }

    // ?active=abc 처럼 파라미터를 지정한 타입(Boolean)으로 변환할 수 없을 때 → 400
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResult<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return toResponse(ErrorCode.INVALID_REQUEST);
    }

    // 요청 본문 검증 실패 (예: @NotBlank, @Pattern 위반) → 400
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResult<Void>> handleValidation(MethodArgumentNotValidException e) {
        return toResponse(ErrorCode.INVALID_REQUEST);
    }

    // 요청 본문을 읽을 수 없음 (예: JSON 문법 오류, 본문 없음, 필드 타입 불일치) → 400
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResult<Void>> handleNotReadable(HttpMessageNotReadableException e) {
        return toResponse(ErrorCode.INVALID_REQUEST);
    }

    // 동시 수정 충돌: 내가 읽은 뒤 다른 요청이 먼저 수정·커밋해서 @Version이 맞지 않음 → 409
    // 커밋 시점에 터지므로 서비스가 아니라 여기서 잡는다
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ApiResult<Void>> handleOptimisticLock(OptimisticLockingFailureException e) {
        log.warn("동시 수정 충돌: {}", e.getMessage());
        return toResponse(ErrorCode.CONCURRENT_MODIFICATION);
    }

    // 없는 경로 (예: /api/v1/vendorz) → 404
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResult<Void>> handleNoResource(NoResourceFoundException e) {
        return toResponse(ErrorCode.RESOURCE_NOT_FOUND);
    }

    // 지원하지 않는 HTTP 메서드 (예: 조회만 되는 주소에 DELETE 요청) → 405
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResult<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return toResponse(ErrorCode.METHOD_NOT_ALLOWED, e.getHeaders());
    }

    // 지원하지 않는 Content-Type (예: JSON 본문을 text/plain으로 보냄) → 415
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResult<Void>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        return toResponse(ErrorCode.UNSUPPORTED_MEDIA_TYPE);
    }

    // 위 핸들러들이 처리하지 못한 모든 예외 → 500
    // 내부 정보(스택 트레이스, SQL)는 응답에 넣지 않고 서버 로그에만 남긴다
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResult<Void>> handleUnexpected(Exception e) {
        log.error("예상하지 못한 오류", e);
        return toResponse(ErrorCode.INTERNAL_ERROR);
    }

    // HTTP 상태 + (헤더는 Jackson 컨버터가 (궁금하면 더 찾아보기)) + 본문(에러 코드 + 메시지)를 건네줌
    // 본문은 공통 응답 형식으로 감싼다 (success = false, error = 에러 코드 + 메시지)
    private ResponseEntity<ApiResult<Void>> toResponse(ErrorCode errorCode) {
        return toResponse(errorCode, new HttpHeaders());
    }

    // 예외가 응답 헤더를 함께 담아 준 경우 (예: 405의 Allow)
    private ResponseEntity<ApiResult<Void>> toResponse(ErrorCode errorCode, HttpHeaders headers) {
        return ResponseEntity.status(errorCode.getStatus())
                .headers(headers)
                .body(ApiResult.failure(errorCode));
    }
}