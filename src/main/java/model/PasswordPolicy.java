package model;

// Password rules, used by BOTH the client (to warn early) and the server (to really enforce).
public final class PasswordPolicy {

    public static final String RULES_TEXT = "At least 8 characters, with 1 uppercase, 1 lowercase, 1 digit and 1 symbol";

    private PasswordPolicy() {
        // utility class, no objects
    }

    // Returns null if the password is OK, otherwise a message saying what is
    // missing
    public static String check(String password) {
        if (password == null || password.length() < 8) {
            return "Password must be at least 8 characters";
        }
        boolean upper = false, lower = false, digit = false, symbol = false;
        for (char c : password.toCharArray()) {
            if (Character.isUpperCase(c))
                upper = true;
            else if (Character.isLowerCase(c))
                lower = true;
            else if (Character.isDigit(c))
                digit = true;
            else if (!Character.isWhitespace(c))
                symbol = true;
        }
        if (!upper)
            return "Password needs at least 1 uppercase letter";
        if (!lower)
            return "Password needs at least 1 lowercase letter";
        if (!digit)
            return "Password needs at least 1 digit";
        if (!symbol)
            return "Password needs at least 1 symbol (like ! . * ? #)";
        return null;
    }
}
