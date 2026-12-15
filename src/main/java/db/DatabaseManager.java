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
import java.util.HexFormat;

public class DatabaseManager {

    private Connection conn;

    public DatabaseManager() {
        try {
            SQLiteConfig config = new SQLiteConfig();
            config.enforceForeignKeys(true); // SQLite'ta FK kontrolü varsayılan KAPALI
            SQLiteDataSource ds = new SQLiteDataSource(config);
            ds.setUrl("jdbc:sqlite:se360.db");
            conn = ds.getConnection();
            createTables();
        } catch (SQLException e) {
            e.printStackTrace();
            System.exit(1); // 0 = başarı demek, hata için 1
        }
    }

    // ======================= TABLOLAR =======================

    private void createTables() throws SQLException {
        String[] ddl = {
                // 1) Kullanıcılar: sürücü ve yolcu (ileride admin) hepsi burada
                "CREATE TABLE IF NOT EXISTS users (" +
                        "  id            INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "  username      TEXT NOT NULL UNIQUE," +
                        "  password_hash TEXT NOT NULL," +
                        "  full_name     TEXT NOT NULL," +
                        "  phone         TEXT," +
                        "  student_no    TEXT UNIQUE," +
                        "  role          TEXT NOT NULL CHECK (role IN ('DRIVER','PASSENGER','ADMIN'))," +
                        "  is_banned     INTEGER NOT NULL DEFAULT 0," +
                        "  created_at    TEXT NOT NULL DEFAULT (datetime('now','localtime')))",

                // 2) Araçlar: her sürücünün bir aracı
                "CREATE TABLE IF NOT EXISTS vehicles (" +
                        "  id         INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "  driver_id  INTEGER NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE," +
                        "  plate      TEXT NOT NULL UNIQUE," +
                        "  model      TEXT," +
                        "  color      TEXT," +
                        "  seat_count INTEGER NOT NULL CHECK (seat_count BETWEEN 1 AND 7))",

                // 3) Yolcunun "beni kampüse götürün" isteği (varış hep kampüs)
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

                // 4) Sürücünün yolculuğu (sefer)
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

                // 5) Davet / rezervasyon: sürücü-yolcu eşleşmesi, koltuk burada kilitlenir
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

                // 6) Şikayetler (ileride admin paneli için)
                "CREATE TABLE IF NOT EXISTS complaints (" +
                        "  id          INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "  reporter_id INTEGER NOT NULL REFERENCES users(id)," +
                        "  reported_id INTEGER NOT NULL REFERENCES users(id)," +
                        "  ride_id     INTEGER REFERENCES rides(id)," +
                        "  reason      TEXT NOT NULL," +
                        "  status      TEXT NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','RESOLVED','REJECTED'))," +
                        "  admin_note  TEXT," +
                        "  created_at  TEXT NOT NULL DEFAULT (datetime('now','localtime')))",

                // 7) Sohbet mesajları (bir yolculuğa bağlı)
                "CREATE TABLE IF NOT EXISTS messages (" +
                        "  id        INTEGER PRIMARY KEY AUTOINCREMENT," +
                        "  ride_id   INTEGER NOT NULL REFERENCES rides(id) ON DELETE CASCADE," +
                        "  sender_id INTEGER NOT NULL REFERENCES users(id)," +
                        "  content   TEXT NOT NULL," +
                        "  sent_at   TEXT NOT NULL DEFAULT (datetime('now','localtime')))",

                // 8) Canlı konum (mevcut tablon, aynen kalıyor)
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

    // ======================= KULLANICI =======================

    public synchronized boolean registerUser(String username, String password, String fullName,
            String phone, String studentNo, UserRole role) {
        String sql = "INSERT INTO users (username, password_hash, full_name, phone, student_no, role) " +
                "VALUES (?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            ps.setString(2, hashPassword(password));
            ps.setString(3, fullName);
            ps.setString(4, phone);
            ps.setString(5, studentNo);
            ps.setString(6, role.name());
            ps.executeUpdate();
            return true;
        } catch (SQLException e) {
            // UNIQUE ihlali: kullanıcı adı veya öğrenci no zaten var
            System.err.println("Kayıt hatası: " + e.getMessage());
            return false;
        }
    }

    // Başarılıysa User döner; şifre yanlışsa veya kullanıcı banlıysa null
    public synchronized User login(String username, String password) {
        String sql = "SELECT * FROM users WHERE username = ? AND password_hash = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            ps.setString(2, hashPassword(password));
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next())
                    return null;
                User u = mapUser(rs);
                return u.banned() ? null : u;
            }
        } catch (SQLException e) {
            System.err.println("Giriş hatası: " + e.getMessage());
            return null;
        }
    }

    public synchronized void setBanned(int userId, boolean banned) {
        String sql = "UPDATE users SET is_banned = ? WHERE id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, banned ? 1 : 0);
            ps.setInt(2, userId);
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("Ban hatası: " + e.getMessage());
        }
    }

    // ResultSet satırını User record'una çevirir
    private User mapUser(ResultSet rs) throws SQLException {
        return new User(
                rs.getInt("id"),
                rs.getString("username"),
                rs.getString("full_name"),
                rs.getString("phone"),
                rs.getString("student_no"),
                UserRole.valueOf(rs.getString("role")),
                rs.getInt("is_banned") == 1);
    }

    // ======================= ARAÇ =======================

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
            System.err.println("Araç ekleme hatası: " + e.getMessage());
            return false;
        }
    }

    // ======================= İSTEK / YOLCULUK =======================

    // Yolcu "beni kampüse götürün" der; oluşan isteğin id'sini döner (-1 = hata)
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
            System.err.println("İstek hatası: " + e.getMessage());
            return -1;
        }
    }

    // Sürücü sefer açar; oluşan seferin id'sini döner (-1 = hata)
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
            System.err.println("Yolculuk oluşturma hatası: " + e.getMessage());
            return -1;
        }
    }

    // Sürücü yakındaki yolcuyu davet eder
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
            System.err.println("Davet hatası: " + e.getMessage());
            return false;
        }
    }

    // ===== KOLTUK KİLİTLEME =====
    // Yolcu daveti kabul eder. Hepsi ya birlikte olur ya hiç olmaz (transaction).
    // Koltuk kalmadıysa false döner.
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
                    requestId = rs.getInt("request_id"); // NULL ise 0 gelir
                }
            }

            // Koltuğu düş: "available_seats > 0" şartı sayesinde eksiye inemez
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE rides SET available_seats = available_seats - 1 " +
                            "WHERE id = ? AND available_seats > 0 AND status = 'PLANNED'")) {
                ps.setInt(1, rideId);
                if (ps.executeUpdate() == 0) { // koltuk kalmamış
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
            System.err.println("Kabul hatası: " + e.getMessage());
            return false;
        } finally {
            try {
                conn.setAutoCommit(true);
            } catch (SQLException ignored) {
            }
        }
    }

    // ======================= ŞİKAYET =======================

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
            System.err.println("Şikayet hatası: " + e.getMessage());
            return false;
        }
    }

    // ======================= KONUM (mevcut, aynen) =======================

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
            System.err.println("Konum kaydetme hatası: " + e.getMessage());
        }
    }

    // ======================= YARDIMCI =======================

    // Şifreyi düz metin saklamıyoruz, SHA-256 özetini saklıyoruz
    private static String hashPassword(String password) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(password.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}