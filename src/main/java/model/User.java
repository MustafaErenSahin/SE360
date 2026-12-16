package model;

public record User(
                int id,
                String studentNo, // login id (must exist in the school records)
                String firstName,
                String lastName,
                String phone, // optional, may be null
                UserRole role,
                boolean banned) {
        public String fullName() {
                return firstName + " " + lastName;
        }
}