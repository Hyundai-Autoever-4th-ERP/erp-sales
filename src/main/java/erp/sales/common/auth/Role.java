package erp.sales.common.auth;

// 사용자 역할 (Auth 서비스 토큰의 role 클레임 값과 같다)
public enum Role {
    ADMIN,
    HQ_MANAGER,
    HQ_STAFF,
    BRANCH_MANAGER,
    BRANCH_STAFF;

    // 지점 사용자인지 (지점 사용자는 자기 지점 데이터만 볼 수 있다)
    public boolean isBranch() {
        return this == BRANCH_MANAGER || this == BRANCH_STAFF;
    }
}