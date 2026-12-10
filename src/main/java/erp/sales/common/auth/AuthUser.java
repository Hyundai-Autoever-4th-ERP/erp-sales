package erp.sales.common.auth;

// 토큰에서 꺼낸 로그인 사용자 정보
public record AuthUser(
        String employeeNumber,  // 사번 (토큰의 sub)
        String name,            // 이름
        Role role,              // 역할
        String tenancyType,     // 소속 유형 (HQ, BRANCH)
        String tenancyCode      // 소속 코드 (본사는 "HQ", 지점은 지점 창고 코드 예: WH-BR-001)
) {
}