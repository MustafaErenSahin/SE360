package db;

import model.DriverLocation;
import org.sqlite.SQLiteDataSource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;

public class DatabaseManager {

    private Connection conn;

    public DatabaseManager() {
        try {
            SQLiteDataSource ds = new SQLiteDataSource();
            ds.setUrl("jdbc:sqlite:se360.db");
            conn = ds.getConnection();
            createTable();
        } catch (SQLException e) {
            e.printStackTrace();
            System.exit(0);
        }
    }

    private void createTable() throws SQLException {
        String sql = "CREATE TABLE IF NOT EXISTS driver_locations (" +
                "driver_id TEXT PRIMARY KEY, " +
                "latitude REAL NOT NULL, " +
                "longitude REAL NOT NULL, " +
                "updated_at TEXT NOT NULL)";

        try (Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(sql);
        }
    }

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
}
