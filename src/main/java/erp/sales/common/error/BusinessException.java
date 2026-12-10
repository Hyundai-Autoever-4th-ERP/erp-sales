package erp.sales.common.error;

import lombok.Getter;

// ErrorCode를 담아서 던지는 예외
@Getter
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    // 생성자
    public BusinessException(ErrorCode errorCode) {

        // 부모 생성자(RuntimeException)에 메시지 전달
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }
}