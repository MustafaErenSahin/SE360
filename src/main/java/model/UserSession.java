package model;

public class UserSession {
    private final String accountId; // student number
    private final UserRole role;
    private final String host;
    private final int port;
    private final int userId; // database id (-1 = unknown)
    private final String token; // session token from LOGIN_OK (null = none)

    public UserSession(String accountId, UserRole role, String host, int port, int userId, String token) {
        this.accountId = accountId;
        this.role = role;
        this.host = host;
        this.port = port;
        this.userId = userId;
        this.token = token;
    }

    // Mustafa's constructor still works (no id, no token)
    public UserSession(String accountId, UserRole role, String host, int port) {
        this(accountId, role, host, port, -1, null);
    }

    public String getAccountId() {
        return accountId;
    }

    public UserRole getRole() {
        return role;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public int getUserId() {
        return userId;
    }

    public String getToken() {
        return token;
    }
}
