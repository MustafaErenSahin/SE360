package model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class PasswordPolicyTest {

    @Test
    void strongPasswordIsAccepted() {
        assertNull(PasswordPolicy.check("Secret123!"));
    }

    @Test
    void nullPasswordIsRejected() {
        assertNotNull(PasswordPolicy.check(null));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Ab1!",        // too short
            "secret123!",  // no uppercase
            "SECRET123!",  // no lowercase
            "SecretPass!", // no digit
            "Secret1234"   // no symbol
    })
    void weakPasswordsAreRejected(String password) {
        assertNotNull(PasswordPolicy.check(password), password + " should be rejected");
    }

    @Test
    void messageExplainsWhatIsMissing() {
        assertEquals("Password needs at least 1 digit", PasswordPolicy.check("SecretPass!"));
    }
}