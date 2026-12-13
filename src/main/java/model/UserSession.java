package model;

public class UserSession {
    private final String accountId;
    private final UserRole role;

    public UserSession(String accountId, UserRole role) {
        this.accountId = accountId;
        this.role = role;
    }

    public String getAccountId() {
        return accountId;
    }

    public UserRole getRole() {
        return role;
    }
}
