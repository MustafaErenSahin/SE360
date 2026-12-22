package db;

import model.DriverLocation;
import model.User;
import model.UserRole;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Comparator;
import java.util.Locale;

public class DatabaseManager {

    private Connection conn;

    public DatabaseManager() {
        this("jdbc:sqlite:se360.db");
    }

    // Tests pass their own database file so the real se360.db is never touched
    public DatabaseManager(String url) {
        try {
            SQLiteConfig config = new SQLiteConfig();
            config.enforceForeignKeys(true); // foreign key checks are OFF by default in SQLite
            SQLiteDataSource ds = new SQLiteDataSource(config);
            ds.setUrl(url);
            conn = ds.getConnection();
            createTables();
            SchoolRecordsSeeder.seed(conn);
            seedAdminAccount();
        } catch (SQLException e) {
            e.printStackTrace();
            System.exit(1); // 0 means success, so use 1 for an error
        }
    }

    private void createTables() throws SQLException {
        String[] ddl = {
                // 0) Fake school records: only students listed here can sign up
                "CREATE TABLE IF NOT EXISTS school_students (" +
                        "  student_no TEXT PRIMARY KEY," +
                        "  first_name TEXT NOT NULL," +
                        "  last_name  TEXT NOT NULL," +
                        "  department TEXT NOT NULL)",

                // 1) Users: drivers and passengers (later admins) all live here
                "CREATE TABLE IF NOT EXISTS users (" +
                        "  id            INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "  student_no    TEXT NOT NULL UNIQUE REFERENCES school_students(student_no)," +
                        "  password_hash TEXT NOT NULL," +
                        "  first_name    TEXT NOT NULL," +
                        "  last_name     TEXT NOT NULL," +
                        "  phone         TEXT," +
                        "  role          TEXT NOT NULL CHECK (role IN ('DRIVER','PASSENGER','ADMIN'))," +
                        "  is_banned     INTEGER NOT NULL DEFAULT 0," +
                        "  created_at    TEXT NOT NULL DEFAULT (datetime('now','localtime')))",

                // 2) Vehicles: one vehicle per driver
                "CREATE TABLE IF NOT EXISTS vehicles (" +
                        "  id         INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "  driver_id  INTEGER NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE," +
                        "  plate      TEXT NOT NULL UNIQUE," +
                        "  model      TEXT," +
                        "  color      TEXT," +
                        "  seat_count INTEGER NOT NULL CHECK (seat_count BETWEEN 1 AND 7))",

                // 3) Passenger's "take me to campus" request (destination is always the campus)
                "CREATE TABLE IF NOT EXISTS ride_requests (" +
                        "  id           INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "  passenger_id INTEGER NOT NULL REFERENCES users(id)," +
                        "  origin_name  TEXT," +
                        "  origin_lat   REAL NOT NULL," +
                        "  origin_lon   REAL NOT NULL," +
                        "  wanted_time  TEXT NOT NULL," +
                        "  status       TEXT NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','MATCHED','CANCELLED','EXPIRED')),"
                        +
                        "  created_at   TEXT NOT NULL DEFAULT (datetime('now','localtime')))",

                // 4) A driver's trip
                "CREATE TABLE IF NOT EXISTS rides (" +
                        "  id              INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "  driver_id       INTEGER NOT NULL REFERENCES users(id)," +
                        "  origin_name     TEXT," +
                        "  origin_lat      REAL NOT NULL," +
                        "  origin_lon      REAL NOT NULL," +
                        "  departure_time  TEXT NOT NULL," +
                        "  available_seats INTEGER NOT NULL CHECK (available_seats >= 0)," +
                        "  total_cost      REAL NOT NULL DEFAULT 0," +
                        "  status          TEXT NOT NULL DEFAULT 'PLANNED' CHECK (status IN ('PLANNED','ONGOING','COMPLETED','CANCELLED')),"
                        +
                        "  created_at      TEXT NOT NULL DEFAULT (datetime('now','localtime')))",

                // 5) Invitation / reservation: driver-passenger match, the seat is locked here
                "CREATE TABLE IF NOT EXISTS reservations (" +
                        "  id           INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "  ride_id      INTEGER NOT NULL REFERENCES rides(id) ON DELETE CASCADE," +
                        "  passenger_id INTEGER NOT NULL REFERENCES users(id)," +
                        "  request_id   INTEGER REFERENCES ride_requests(id)," +
                        "  status       TEXT NOT NULL DEFAULT 'INVITED' CHECK (status IN ('INVITED','ACCEPTED','REJECTED','CANCELLED')),"
                        +
                        "  cost_share   REAL NOT NULL DEFAULT 0," +
                        "  created_at   TEXT NOT NULL DEFAULT (datetime('now','localtime'))," +
                        "  UNIQUE (ride_id, passenger_id))",

                // 6) Complaints (for the admin panel later)
                "CREATE TABLE IF NOT EXISTS complaints (" +
                        "  id          INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "  reporter_id INTEGER NOT NULL REFERENCES users(id)," +
                        "  reported_id INTEGER NOT NULL REFERENCES users(id)," +
                        "  ride_id     INTEGER REFERENCES rides(id)," +
                        "  reason      TEXT NOT NULL," +
                        "  status      TEXT NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','RESOLVED','REJECTED'))," +
                        "  admin_note  TEXT," +
                        "  created_at  TEXT NOT NULL DEFAULT (datetime('now','localtime')))",

                // 7) Chat messages (belong to a trip)
                "CREATE TABLE IF NOT EXISTS messages (" +
                        "  id        INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "  ride_id   INTEGER NOT NULL REFERENCES rides(id) ON DELETE CASCADE," +
                        "  sender_id INTEGER NOT NULL REFERENCES users(id)," +
                        "  content   TEXT NOT NULL," +
                        "  sent_at   TEXT NOT NULL DEFAULT (datetime('now','localtime')))",

                // 8) Live location (existing table, unchanged)
                "CREATE TABLE IF NOT EXISTS driver_locations (" +
                        "  driver_id  TEXT PRIMARY KEY," +
                        "  latitude   REAL NOT NULL," +
                        "  longitude  REAL NOT NULL," +
                        "  updated_at TEXT NOT NULL)"
        };

        try (Statement stmt = conn.createStatement()) {
            for (String sql : ddl) {
                stmt.executeUpdate(sql);
            }
        }
    }

    // ======================= 1) ACCOUNT =======================

    public enum SignupResult {
        OK,
        NOT_IN_SCHOOL, // student number is not in school records
        NAME_MISMATCH, // number exists but the name is different
        ALREADY_REGISTERED, // this student already has an account
        ERROR
    }

    public synchronized SignupResult registerUser(String studentNo, String password, String firstName,
            String lastName, String phone, UserRole role) {
        // 1) Is this student in the school records, and does the name match?
        String officialFirst, officialLast;
        String checkSql = "SELECT first_name, last_name FROM school_students WHERE student_no = ?";
        try (PreparedStatement ps = conn.prepareStatement(checkSql)) {
            ps.setString(1, studentNo);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return SignupResult.NOT_IN_SCHOOL;
                }
                officialFirst = rs.getString("first_name");
                officialLast = rs.getString("last_name");
                // equalsIgnoreCase also works for Turkish letters like "ı/I" and "i/İ"
                boolean sameName = officialFirst.equalsIgnoreCase(firstName)
                        && officialLast.equalsIgnoreCase(lastName);
                if (!sameName) {
                    return SignupResult.NAME_MISMATCH;
                }
            }
        } catch (SQLException e) {
            System.err.println("Signup check error: " + e.getMessage());
            return SignupResult.ERROR;
        }

        // 2) Create the account (UNIQUE student_no stops a second account).
        // We save the name as written in school records, not as the user typed it.
        String sql = "INSERT INTO users (student_no, password_hash, first_name, last_name, phone, role) " +
                "VALUES (?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, studentNo);
            ps.setString(2, hashPassword(password));
            ps.setString(3, officialFirst);
            ps.setString(4, officialLast);
            ps.setString(5, phone);
            ps.setString(6, role.name());
            ps.executeUpdate();
            return SignupResult.OK;
        } catch (SQLException e) {
            if (e.getMessage() != null && e.getMessage().contains("UNIQUE")) {
                return SignupResult.ALREADY_REGISTERED;
            }
            System.err.println("Signup error: " + e.getMessage());
            return SignupResult.ERROR;
        }
    }

    // Returns the User on success; null if the password is wrong or the user is
    // banned
    public synchronized User login(String studentNo, String password) {
        String sql = "SELECT * FROM users WHERE student_no = ? AND password_hash = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, studentNo);
            ps.setString(2, hashPassword(password));
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next())
                    return null;
                User u = mapUser(rs);
                return u.banned() ? null : u;
            }
        } catch (SQLException e) {
            System.err.println("Login error: " + e.getMessage());
            return null;
        }
    }

    // Converts a ResultSet row into a User record
    private User mapUser(ResultSet rs) throws SQLException {
        return new User(
                rs.getInt("id"),
                rs.getString("student_no"),
                rs.getString("first_name"),
                rs.getString("last_name"),
                rs.getString("phone"),
                UserRole.valueOf(rs.getString("role")),
                rs.getInt("is_banned") == 1);
    }

    // We don't store the plain password, only its SHA-256 hash
    private static String hashPassword(String password) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(password.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // Creates one demo admin account if it does not exist yet.
    // Nobody can sign up as ADMIN, so the server creates this account itself.
    private void seedAdminAccount() throws SQLException {
        // users.student_no is a foreign key, so the school record must exist first
        String schoolSql = "INSERT OR IGNORE INTO school_students (student_no, first_name, last_name, department) "
                + "VALUES ('admin', 'System', 'Admin', 'IT Office')";
        try (Statement st = conn.createStatement()) {
            st.executeUpdate(schoolSql);
        }

        String userSql = "INSERT OR IGNORE INTO users (student_no, password_hash, first_name, last_name, role) "
                + "VALUES ('admin', ?, 'System', 'Admin', 'ADMIN')";
        try (PreparedStatement ps = conn.prepareStatement(userSql)) {
            ps.setString(1, hashPassword("Admin123!"));
            ps.executeUpdate();
        }
    }

    // ======================= 2) RIDES =======================

    // Current local time in the same text format we store: "2026-12-20 08:30"
    // (text in this format sorts like time, so we can compare with > and <)
    private static final String NOW_SQL = "strftime('%Y-%m-%d %H:%M', 'now', 'localtime')";

    // Does this driver already have a planned ride at exactly this time?
    public synchronized boolean driverHasRideAt(int driverId, String departureTime) {
        String sql = "SELECT 1 FROM rides WHERE driver_id = ? AND departure_time = ? AND status = 'PLANNED'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, driverId);
            ps.setString(2, departureTime);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            System.err.println("Ride check error: " + e.getMessage());
            return false;
        }
    }

    // Driver creates a trip; returns the new ride id (-1 = error)
    public synchronized int createRide(int driverId, String originName, double lat, double lon,
            String departureTime, int seats, double totalCost) {
        String sql = "INSERT INTO rides (driver_id, origin_name, origin_lat, origin_lon, departure_time, " +
                "available_seats, total_cost) VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, driverId);
            ps.setString(2, originName);
            ps.setDouble(3, lat);
            ps.setDouble(4, lon);
            ps.setString(5, departureTime);
            ps.setInt(6, seats);
            ps.setDouble(7, totalCost);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getInt(1) : -1;
            }
        } catch (SQLException e) {
            System.err.println("Create ride error: " + e.getMessage());
            return -1;
        }
    }

    // Rides a passenger can see: future planned rides that still have a seat,
    // plus the rides this passenger already reserved (marked [RESERVED])
    // Row: "8 - [RESERVED] Alsancak - 2026-12-20 15:45 - 1 seats left - 150.0 TL -
    // Ayşe Yılmaz"
    public synchronized List<String> getOpenRides(int passengerId, Double pLat, Double pLon) {
        List<String> rides = new ArrayList<>();
        Map<String, Double> detours = new LinkedHashMap<>();
        boolean hasLoc = pLat != null && pLon != null;
        String sql = "SELECT r.id, r.origin_name, r.origin_lat, r.origin_lon, r.departure_time, "
                + "  r.available_seats, r.total_cost, u.first_name, u.last_name, my.id AS my_reservation "
                + "FROM rides r JOIN users u ON u.id = r.driver_id "
                + "LEFT JOIN reservations my ON my.ride_id = r.id AND my.passenger_id = ? AND my.status = 'ACCEPTED' "
                + "WHERE r.status = 'PLANNED' AND r.departure_time > " + NOW_SQL + " "
                + "  AND (r.available_seats > 0 OR my.id IS NOT NULL) "
                + "ORDER BY r.departure_time";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, passengerId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    boolean mine = rs.getObject("my_reservation") != null;
                    String line = rs.getInt("id") + " - " + (mine ? "[RESERVED] " : "")
                            + rs.getString("origin_name") + " - " + rs.getString("departure_time")
                            + " - " + rs.getInt("available_seats") + " seats left - "
                            + rs.getDouble("total_cost") + " TL - "
                            + rs.getString("first_name") + " " + rs.getString("last_name");
                    if (hasLoc) {
                        double lat = rs.getDouble("origin_lat"), lon = rs.getDouble("origin_lon");
                        double detour = Math.max(0, distanceKm(lat, lon, pLat, pLon)
                                + distanceKm(pLat, pLon, CAMPUS_LAT, CAMPUS_LON)
                                - distanceKm(lat, lon, CAMPUS_LAT, CAMPUS_LON));
                        line += String.format(Locale.US, " (+%.1f km)", detour);
                        detours.put(line, detour);
                    }
                    rides.add(line);
                }
            }
        } catch (SQLException e) {
            System.err.println("List rides error: " + e.getMessage());
        }
        if (hasLoc)
            rides.sort(Comparator.comparingDouble(detours::get));
        return rides;
    }

    public enum ReserveResult {
        OK, DEPARTED, FULL, TIME_CLASH, ERROR
    }

    // Locks one seat. Rule: a passenger can't hold two seats less than 1 hour apart
    public synchronized ReserveResult reserveRide(int rideId, int passengerId) {
        try {
            conn.setAutoCommit(false);

            // 0) Has this ride already left? Then nobody can join it any more
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT 1 FROM rides WHERE id = ? AND departure_time > " + NOW_SQL)) {
                ps.setInt(1, rideId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        conn.rollback();
                        return ReserveResult.DEPARTED;
                    }
                }
            }

            // 1) Does this passenger already have a seat less than 60 minutes away from
            // this ride?
            // julianday() turns "2026-12-20 08:30" into a number of days,
            // so (difference * 24 * 60) = difference in minutes
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT COUNT(*) FROM reservations res JOIN rides r ON r.id = res.ride_id " +
                            "WHERE res.passenger_id = ? AND res.status = 'ACCEPTED' AND r.status = 'PLANNED' " +
                            "AND abs(julianday(r.departure_time) - " +
                            "    julianday((SELECT departure_time FROM rides WHERE id = ?))) * 24 * 60 < 60")) {
                ps.setInt(1, passengerId);
                ps.setInt(2, rideId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0) {
                        conn.rollback();
                        return ReserveResult.TIME_CLASH;
                    }
                }
            }

            // 2) Take a seat only if one is free (this is the seat lock)
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE rides SET available_seats = available_seats - 1 " +
                            "WHERE id = ? AND available_seats > 0 AND status = 'PLANNED'")) {
                ps.setInt(1, rideId);
                if (ps.executeUpdate() == 0) {
                    conn.rollback();
                    return ReserveResult.FULL;
                }
            }

            // 3) Save the reservation
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO reservations (ride_id, passenger_id, status) VALUES (?, ?, 'ACCEPTED')")) {
                ps.setInt(1, rideId);
                ps.setInt(2, passengerId);
                ps.executeUpdate();
            }

            conn.commit();
            return ReserveResult.OK;
        } catch (SQLException e) {
            System.err.println("Reserve error: " + e.getMessage());
            try {
                conn.rollback();
            } catch (SQLException ignored) {
            }
            return ReserveResult.ERROR;
        } finally {
            try {
                conn.setAutoCommit(true);
            } catch (SQLException ignored) {
            }
        }
    }

    // Driver cancels one of their own upcoming rides.
    // Returns the ids of the passengers who had a seat (to notify them),
    // or null if this is not the driver's upcoming ride.
    public synchronized List<Integer> cancelRide(int rideId, int driverId) {
        try {
            conn.setAutoCommit(false);

            // 1) Is it this driver's ride, still planned and not left yet?
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT 1 FROM rides WHERE id = ? AND driver_id = ? AND status = 'PLANNED' "
                            + "AND departure_time > " + NOW_SQL)) {
                ps.setInt(1, rideId);
                ps.setInt(2, driverId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        conn.rollback();
                        return null;
                    }
                }
            }

            // 2) Who had a seat? (we tell them after cancelling)
            List<Integer> passengers = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT passenger_id FROM reservations WHERE ride_id = ? AND status = 'ACCEPTED'")) {
                ps.setInt(1, rideId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        passengers.add(rs.getInt("passenger_id"));
                    }
                }
            }

            // 3) Cancel the seats and the ride. We don't DELETE: old reports still point to
            // this ride
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE reservations SET status = 'CANCELLED' WHERE ride_id = ? AND status = 'ACCEPTED'")) {
                ps.setInt(1, rideId);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE rides SET status = 'CANCELLED' WHERE id = ?")) {
                ps.setInt(1, rideId);
                ps.executeUpdate();
            }

            conn.commit();
            return passengers;
        } catch (SQLException e) {
            System.err.println("Cancel ride error: " + e.getMessage());
            try {
                conn.rollback();
            } catch (SQLException ignored) {
            }
            return null;
        } finally {
            try {
                conn.setAutoCommit(true);
            } catch (SQLException ignored) {
            }
        }
    }

    // Ids of this driver's planned rides that haven't left yet (used when banning)
    public synchronized List<Integer> getUpcomingRideIds(int driverId) {
        List<Integer> ids = new ArrayList<>();
        String sql = "SELECT id FROM rides WHERE driver_id = ? AND status = 'PLANNED' "
                + "AND departure_time > " + NOW_SQL;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, driverId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getInt("id"));
                }
            }
        } catch (SQLException e) {
            System.err.println("Upcoming rides error: " + e.getMessage());
        }
        return ids;
    }

    // Who is the driver of this ride? (-1 = ride not found)
    public synchronized int getRideDriverId(int rideId) {
        try (PreparedStatement ps = conn.prepareStatement("SELECT driver_id FROM rides WHERE id = ?")) {
            ps.setInt(1, rideId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : -1;
            }
        } catch (SQLException e) {
            System.err.println("Ride driver error: " + e.getMessage());
            return -1;
        }
    }

    // The driver's planned rides, each as
    // "id,origin,time,freeSeats,takenSeats,cost,names"
    // names = accepted passengers joined with "/" (or "-" if nobody yet)
    public synchronized List<String> getRidesOfDriver(int driverId) {
        List<String> list = new ArrayList<>();
        String sql = "SELECT r.id, r.origin_name, r.departure_time, r.available_seats, r.total_cost, "
                + "  (SELECT COUNT(*) FROM reservations res "
                + "     WHERE res.ride_id = r.id AND res.status = 'ACCEPTED'), "
                // each passenger as "id:First Last" so the driver can pick one to report
                + "  (SELECT GROUP_CONCAT(u.id || ':' || u.first_name || ' ' || u.last_name, '/') FROM reservations res "
                + "     JOIN users u ON u.id = res.passenger_id "
                + "     WHERE res.ride_id = r.id AND res.status = 'ACCEPTED'), "
                + "  r.departure_time <= " + NOW_SQL + " AS done, " // 1 = already left, 0 = upcoming
                + "  r.status AS ride_status "
                + "FROM rides r "
                // upcoming rides + rides of the last 7 days (so they can still be reported)
                + "WHERE r.driver_id = ? AND r.status IN ('PLANNED', 'CANCELLED') "
                + "  AND r.departure_time > strftime('%Y-%m-%d %H:%M', 'now', 'localtime', '-7 days') "
                + "ORDER BY r.departure_time";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, driverId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String names = rs.getString(7); // null when there are no passengers
                    double share = rs.getDouble(5) / (rs.getInt(6) + 1.0);
                    String state = rs.getInt("done") == 1 ? "done" : "upcoming";
                    if ("CANCELLED".equals(rs.getString("ride_status")))
                        state = "cancelled";
                    list.add(rs.getInt(1) + "," + rs.getString(2) + "," + rs.getString(3) + ","
                            + rs.getInt(4) + "," + rs.getInt(6) + "," + rs.getDouble(5) + ","
                            + (names == null ? "-" : names) + ","
                            + state + ","
                            + String.format(Locale.US, "%.2f", share));
                }
            }
        } catch (SQLException e) {
            System.err.println("My rides error: " + e.getMessage());
        }
        return list;
    }

    // The passenger's upcoming seats, each as
    // "rideId,origin,time,lat,lon,driverName"
    public synchronized List<String> getMySeats(int passengerId) {
        List<String> seats = new ArrayList<>();
        String sql = "SELECT r.id, r.origin_name, r.departure_time, r.origin_lat, r.origin_lon, "
                + "u.first_name, u.last_name, u.student_no, r.total_cost, " // student_no = driver's key in LOCATIONS
                + "(SELECT COUNT(*) FROM reservations x WHERE x.ride_id = r.id AND x.status = 'ACCEPTED') AS taken, "
                + "r.departure_time <= " + NOW_SQL + " AS done, " // 1 = already left, 0 = upcoming
                + "r.status AS ride_status "
                + "FROM reservations res "
                + "JOIN rides r ON res.ride_id = r.id "
                + "JOIN users u ON r.driver_id = u.id "
                // cancelRide() sets both the ride and its seats to CANCELLED
                + "WHERE res.passenger_id = ? "
                + "  AND ((res.status = 'ACCEPTED' AND r.status = 'PLANNED') "
                + "    OR (res.status = 'CANCELLED' AND r.status = 'CANCELLED')) "
                // upcoming seats + seats of the last 7 days (so they can still be reported)
                + "  AND r.departure_time > strftime('%Y-%m-%d %H:%M', 'now', 'localtime', '-7 days') "
                + "ORDER BY r.departure_time";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, passengerId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int id = rs.getInt("id");
                    String origin = rs.getString("origin_name");
                    String time = rs.getString("departure_time");
                    double lat = rs.getDouble("origin_lat");
                    double lon = rs.getDouble("origin_lon");
                    String driverName = rs.getString("first_name") + " " + rs.getString("last_name");

                    String state = rs.getInt("done") == 1 ? "done" : "upcoming";
                    if ("CANCELLED".equals(rs.getString("ride_status")))
                        state = "cancelled";
                    double share = rs.getDouble("total_cost") / (rs.getInt("taken") + 1.0);
                    seats.add(id + "," + origin + "," + time + "," + lat + "," + lon + "," + driverName + "," + state
                            + "," + rs.getString("student_no") + ","
                            + String.format(Locale.US, "%.2f", share));
                }
            }
        } catch (SQLException e) {
            System.err.println("My seats error: " + e.getMessage());
        }
        return seats;
    }

    // ======================= 3) RIDE EXTRAS: REPORT AND CHAT
    // =======================

    // Did this passenger really have a seat on this ride?
    public synchronized boolean hasSeatOn(int passengerId, int rideId) {
        String sql = "SELECT 1 FROM reservations WHERE passenger_id = ? AND ride_id = ? AND status = 'ACCEPTED'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, passengerId);
            ps.setInt(2, rideId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            System.err.println("Seat check error: " + e.getMessage());
            return false;
        }
    }

    // Has this person already reported this person for this ride? (one report each)
    public synchronized boolean hasReported(int reporterId, int reportedId, int rideId) {
        String sql = "SELECT 1 FROM complaints WHERE reporter_id = ? AND reported_id = ? AND ride_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, reporterId);
            ps.setInt(2, reportedId);
            ps.setInt(3, rideId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            System.err.println("Report check error: " + e.getMessage());
            return true; // on error, don't allow a duplicate
        }
    }

    public synchronized boolean createComplaint(int reporterId, int reportedId, Integer rideId, String reason) {
        String sql = "INSERT INTO complaints (reporter_id, reported_id, ride_id, reason) VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, reporterId);
            ps.setInt(2, reportedId);
            if (rideId == null)
                ps.setNull(3, java.sql.Types.INTEGER);
            else
                ps.setInt(3, rideId);
            ps.setString(4, reason);
            ps.executeUpdate();
            return true;
        } catch (SQLException e) {
            System.err.println("Complaint error: " + e.getMessage());
            return false;
        }
    }

    // Saves one chat message of a ride
    public synchronized boolean saveMessage(int rideId, int senderId, String content) {
        String sql = "INSERT INTO messages (ride_id, sender_id, content) VALUES (?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, rideId);
            ps.setInt(2, senderId);
            ps.setString(3, content);
            ps.executeUpdate();
            return true;
        } catch (SQLException e) {
            System.err.println("Chat error: " + e.getMessage());
            return false;
        }
    }

    // Ids of passengers who hold a seat on this ride
    public synchronized List<Integer> getPassengerIds(int rideId) {
        List<Integer> ids = new ArrayList<>();
        String sql = "SELECT passenger_id FROM reservations WHERE ride_id = ? AND status = 'ACCEPTED'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, rideId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getInt("passenger_id"));
                }
            }
        } catch (SQLException e) {
            System.err.println("Passenger ids error: " + e.getMessage());
        }
        return ids;
    }

    // ======================= 4) ADMIN =======================

    // Returns every complaint for the admin panel, open ones first, newest first.
    // Each row: id, reporterName, reportedId, reportedName, rideId, reason, status,
    // createdAt
    public synchronized List<String[]> listComplaints() {
        List<String[]> rows = new ArrayList<>();
        String sql = "SELECT c.id, c.reported_id, c.ride_id, c.reason, c.status, c.created_at, " +
                "  r.first_name || ' ' || r.last_name AS reporter_name, " +
                "  t.first_name || ' ' || t.last_name AS reported_name " +
                "FROM complaints c " +
                "JOIN users r ON r.id = c.reporter_id " +
                "JOIN users t ON t.id = c.reported_id " +
                "ORDER BY (c.status = 'OPEN') DESC, c.id DESC";
        try (Statement st = conn.createStatement();
                ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                String rideId = rs.getString("ride_id");
                rows.add(new String[] {
                        rs.getString("id"),
                        rs.getString("reporter_name"),
                        rs.getString("reported_id"),
                        rs.getString("reported_name"),
                        rideId == null ? "-" : rideId,
                        rs.getString("reason"),
                        rs.getString("status"),
                        rs.getString("created_at")
                });
            }
        } catch (SQLException e) {
            System.err.println("List complaints error: " + e.getMessage());
        }
        return rows;
    }

    // Marks a complaint as RESOLVED or REJECTED. Returns false if nothing changed.
    public synchronized boolean setComplaintStatus(int complaintId, String status) {
        String sql = "UPDATE complaints SET status = ? WHERE id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setInt(2, complaintId);
            return ps.executeUpdate() == 1; // 1 row updated = this id exists
        } catch (SQLException e) {
            System.err.println("Complaint status error: " + e.getMessage());
            return false;
        }
    }

    public synchronized void setBanned(int userId, boolean banned) {
        String sql = "UPDATE users SET is_banned = ? WHERE id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, banned ? 1 : 0);
            ps.setInt(2, userId);
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("Ban error: " + e.getMessage());
        }
    }

    // Returns every user (for the admin panel), newest first
    public synchronized List<User> listUsers() {
        List<User> users = new ArrayList<>();
        String sql = "SELECT * FROM users ORDER BY id DESC";
        try (Statement st = conn.createStatement();
                ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                users.add(mapUser(rs));
            }
        } catch (SQLException e) {
            System.err.println("List users error: " + e.getMessage());
        }
        return users;
    }

    // Runs a query like "SELECT COUNT(*) ..." and returns the single number
    private int queryInt(String sql) {
        try (Statement st = conn.createStatement();
                ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (SQLException e) {
            System.err.println("Count error: " + e.getMessage());
            return 0;
        }
    }

    // Counts for the admin statistics tab (name -> number)
    public synchronized Map<String, Integer> getStats() {
        Map<String, Integer> s = new LinkedHashMap<>();
        s.put("users", queryInt("SELECT COUNT(*) FROM users"));
        s.put("drivers", queryInt("SELECT COUNT(*) FROM users WHERE role = 'DRIVER'"));
        s.put("passengers", queryInt("SELECT COUNT(*) FROM users WHERE role = 'PASSENGER'"));
        s.put("banned", queryInt("SELECT COUNT(*) FROM users WHERE is_banned = 1"));
        s.put("rides", queryInt("SELECT COUNT(*) FROM rides"));
        s.put("acceptedSeats", queryInt("SELECT COUNT(*) FROM reservations WHERE status = 'ACCEPTED'"));
        return s;
    }

    // Average petrol car: about 0.12 kg CO2 per km
    private static final double CO2_KG_PER_KM = 0.12;
    private static final double CAMPUS_LAT = 38.3878;
    private static final double CAMPUS_LON = 27.0434;

    // Every ACCEPTED seat = one car trip that did not happen
    public synchronized double getCo2SavedKg() {
        String sql = "SELECT r.origin_lat, r.origin_lon FROM reservations res "
                + "JOIN rides r ON r.id = res.ride_id WHERE res.status = 'ACCEPTED'";
        double totalKm = 0;
        try (Statement st = conn.createStatement();
                ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                totalKm += distanceKm(rs.getDouble(1), rs.getDouble(2), CAMPUS_LAT, CAMPUS_LON);
            }
        } catch (SQLException e) {
            System.err.println("CO2 error: " + e.getMessage());
        }
        return totalKm * CO2_KG_PER_KM;
    }

    // Straight-line distance between two GPS points in km (Haversine formula)
    private static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        final double EARTH_RADIUS_KM = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                        * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return EARTH_RADIUS_KM * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    // ======================= 5) LIVE MAP =======================

    public synchronized void saveDriverLocation(String driverId, DriverLocation location) {
        String sql = "INSERT OR REPLACE INTO driver_locations " +
                "(driver_id, latitude, longitude, updated_at) " +
                "VALUES (?, ?, ?, datetime('now', 'localtime'))";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, driverId);
            ps.setDouble(2, location.getLatitude());
            ps.setDouble(3, location.getLongitude());
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("Save location error: " + e.getMessage());
        }
    }

    // ======================= 6) NOT USED YET (old invite flow, kept for later)
    // =======================

    public synchronized boolean addVehicle(int driverId, String plate, String model, String color, int seatCount) {
        String sql = "INSERT INTO vehicles (driver_id, plate, model, color, seat_count) VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, driverId);
            ps.setString(2, plate);
            ps.setString(3, model);
            ps.setString(4, color);
            ps.setInt(5, seatCount);
            ps.executeUpdate();
            return true;
        } catch (SQLException e) {
            System.err.println("Add vehicle error: " + e.getMessage());
            return false;
        }
    }

    // Passenger says "take me to campus"; returns the new request id (-1 = error)
    public synchronized int createRideRequest(int passengerId, String originName,
            double lat, double lon, String wantedTime) {
        String sql = "INSERT INTO ride_requests (passenger_id, origin_name, origin_lat, origin_lon, wanted_time) " +
                "VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, passengerId);
            ps.setString(2, originName);
            ps.setDouble(3, lat);
            ps.setDouble(4, lon);
            ps.setString(5, wantedTime);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getInt(1) : -1;
            }
        } catch (SQLException e) {
            System.err.println("Ride request error: " + e.getMessage());
            return -1;
        }
    }

    // Driver invites a nearby passenger
    public synchronized boolean invitePassenger(int rideId, int passengerId, Integer requestId) {
        String sql = "INSERT INTO reservations (ride_id, passenger_id, request_id) VALUES (?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, rideId);
            ps.setInt(2, passengerId);
            if (requestId == null)
                ps.setNull(3, java.sql.Types.INTEGER);
            else
                ps.setInt(3, requestId);
            ps.executeUpdate();
            return true;
        } catch (SQLException e) {
            System.err.println("Invite error: " + e.getMessage());
            return false;
        }
    }

    // ===== SEAT LOCKING =====
    // Passenger accepts the invitation. Either everything happens or nothing
    // (transaction).
    // Returns false if there is no seat left.
    public synchronized boolean acceptInvitation(int reservationId) {
        try {
            conn.setAutoCommit(false);

            int rideId, requestId;
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT ride_id, request_id FROM reservations WHERE id = ? AND status = 'INVITED'")) {
                ps.setInt(1, reservationId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        conn.rollback();
                        return false;
                    }
                    rideId = rs.getInt("ride_id");
                    requestId = rs.getInt("request_id"); // returns 0 if NULL
                }
            }

            // Take a seat: the "available_seats > 0" condition keeps it from going negative
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE rides SET available_seats = available_seats - 1 " +
                            "WHERE id = ? AND available_seats > 0 AND status = 'PLANNED'")) {
                ps.setInt(1, rideId);
                if (ps.executeUpdate() == 0) { // no seat left
                    conn.rollback();
                    return false;
                }
            }

            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE reservations SET status = 'ACCEPTED' WHERE id = ?")) {
                ps.setInt(1, reservationId);
                ps.executeUpdate();
            }

            if (requestId != 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE ride_requests SET status = 'MATCHED' WHERE id = ?")) {
                    ps.setInt(1, requestId);
                    ps.executeUpdate();
                }
            }

            conn.commit();
            return true;
        } catch (SQLException e) {
            try {
                conn.rollback();
            } catch (SQLException ignored) {
            }
            System.err.println("Accept error: " + e.getMessage());
            return false;
        } finally {
            try {
                conn.setAutoCommit(true);
            } catch (SQLException ignored) {
            }
        }
    }
}
