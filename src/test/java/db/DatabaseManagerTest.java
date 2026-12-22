package db;

import model.User;
import model.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseManagerTest {

    @TempDir(cleanup = CleanupMode.NEVER) // Windows can't delete the open database file
    Path tempDir; // JUnit creates an empty folder for every test

    private DatabaseManager db;

    @BeforeEach
    void setUp() {
        db = new DatabaseManager("jdbc:sqlite:" + tempDir.resolve("test.db"));
    }

    // A departure time one day from now, in the format the database stores
    private static String tomorrow() {
        return LocalDateTime.now().plusDays(1).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }

    private User signUpAndLogin(String studentNo, String first, String last, UserRole role) {
        db.registerUser(studentNo, "Secret123!", first, last, null, role);
        return db.login(studentNo, "Secret123!");
    }

    // ---------- sign up and login ----------

    @Test
    void unknownStudentNumberCannotSignUp() {
        assertEquals(DatabaseManager.SignupResult.NOT_IN_SCHOOL,
                db.registerUser("99999999999", "Secret123!", "Ali", "Veli", null, UserRole.PASSENGER));
    }

    @Test
    void wrongNameCannotSignUp() {
        assertEquals(DatabaseManager.SignupResult.NAME_MISMATCH,
                db.registerUser("20210601002", "Secret123!", "Ali", "Kaya", null, UserRole.DRIVER));
    }

    @Test
    void signUpThenLoginWorks() {
        assertEquals(DatabaseManager.SignupResult.OK,
                db.registerUser("20210601002", "Secret123!", "Mehmet", "Kaya", null, UserRole.DRIVER));
        User user = db.login("20210601002", "Secret123!");
        assertNotNull(user);
        assertEquals("Mehmet Kaya", user.fullName());
        assertEquals(UserRole.DRIVER, user.role());
    }

    @Test
    void sameStudentCannotSignUpTwice() {
        db.registerUser("20210601002", "Secret123!", "Mehmet", "Kaya", null, UserRole.DRIVER);
        assertEquals(DatabaseManager.SignupResult.ALREADY_REGISTERED,
                db.registerUser("20210601002", "Other123!", "Mehmet", "Kaya", null, UserRole.PASSENGER));
    }

    @Test
    void wrongPasswordCannotLogin() {
        db.registerUser("20210601002", "Secret123!", "Mehmet", "Kaya", null, UserRole.DRIVER);
        assertNull(db.login("20210601002", "Wrong123!"));
    }

    @Test
    void bannedUserCannotLogin() {
        User user = signUpAndLogin("20210601002", "Mehmet", "Kaya", UserRole.DRIVER);
        db.setBanned(user.id(), true);
        assertNull(db.login("20210601002", "Secret123!"));
    }

    // ---------- reservations ----------

    @Test
    void lastSeatCanBeTakenOnlyOnce() {
        User driver = signUpAndLogin("20210601002", "Mehmet", "Kaya", UserRole.DRIVER);
        User first = signUpAndLogin("20210601003", "Zeynep", "Demir", UserRole.PASSENGER);
        User second = signUpAndLogin("20220603006", "Emre", "Arslan", UserRole.PASSENGER);
        int rideId = db.createRide(driver.id(), "Alsancak", 38.437, 27.144, tomorrow(), 1, 150);

        assertEquals(DatabaseManager.ReserveResult.OK, db.reserveRide(rideId, first.id()));
        assertEquals(DatabaseManager.ReserveResult.FULL, db.reserveRide(rideId, second.id()));
        assertTrue(db.hasSeatOn(first.id(), rideId));
        assertFalse(db.hasSeatOn(second.id(), rideId));
    }

    @Test
    void rideInThePastCannotBeReserved() {
        User driver = signUpAndLogin("20210601002", "Mehmet", "Kaya", UserRole.DRIVER);
        User passenger = signUpAndLogin("20210601003", "Zeynep", "Demir", UserRole.PASSENGER);
        int rideId = db.createRide(driver.id(), "Alsancak", 38.437, 27.144, "2020-01-01 08:00", 3, 150);

        assertEquals(DatabaseManager.ReserveResult.DEPARTED, db.reserveRide(rideId, passenger.id()));
    }

    // ---------- reports ----------

    @Test
    void reportIsSavedAndRemembered() {
        User driver = signUpAndLogin("20210601002", "Mehmet", "Kaya", UserRole.DRIVER);
        User passenger = signUpAndLogin("20210601003", "Zeynep", "Demir", UserRole.PASSENGER);
        int rideId = db.createRide(driver.id(), "Alsancak", 38.437, 27.144, tomorrow(), 3, 150);

        assertFalse(db.hasReported(passenger.id(), driver.id(), rideId));
        assertTrue(db.createComplaint(passenger.id(), driver.id(), rideId, "Driver was late"));
        assertTrue(db.hasReported(passenger.id(), driver.id(), rideId));
    }
}