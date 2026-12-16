package model;

public class UserSession {
    private final String accountId;
    private final UserRole role;
    private final String host;
    private final int port;

    public UserSession(String accountId, UserRole role, String host, int port) {
        this.accountId = accountId;
        this.role = role;
        this.host = host;
        this.port = port;
    }

    public String getAccountId() { return accountId; }
    public UserRole getRole() { return role; }
    public String getHost() { return host; }
    public int getPort() { return port; }
}
