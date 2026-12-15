package model;

public record User(
        int id,
        String username,
        String fullName,
        String phone,
        String studentNo,
        UserRole role,
        boolean banned) {
}