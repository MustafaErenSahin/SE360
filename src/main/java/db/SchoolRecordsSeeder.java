package db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

// Fake school records for demo/testing: only these students can sign up.
public final class SchoolRecordsSeeder {

    private static final String[][] STUDENTS = {
            { "20210601008", "Bade", "Balcı", "Software Engineering" },
            { "20210601001", "Ayşe", "Yılmaz", "Software Engineering" },
            { "20210601002", "Mehmet", "Kaya", "Software Engineering" },
            { "20210601003", "Zeynep", "Demir", "Software Engineering" },
            { "20210602004", "Can", "Şahin", "Computer Engineering" },
            { "20210602005", "Elif", "Çelik", "Computer Engineering" },
            { "20220603006", "Emre", "Arslan", "Industrial Engineering" },
            { "20220603007", "Selin", "Doğan", "Industrial Engineering" },
            { "20220604008", "Burak", "Koç", "Business Administration" },
            { "20230604009", "İrem", "Aydın", "Business Administration" },
            { "20230605010", "Ozan", "Öztürk", "Architecture" }
    };

    private SchoolRecordsSeeder() {
        // utility class, no objects
    }

    // Fills the school_students table (INSERT OR IGNORE skips rows that already
    // exist)
    public static void seed(Connection conn) throws SQLException {
        String sql = "INSERT OR IGNORE INTO school_students (student_no, first_name, last_name, department) " +
                "VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (String[] st : STUDENTS) {
                ps.setString(1, st[0]);
                ps.setString(2, st[1]);
                ps.setString(3, st[2]);
                ps.setString(4, st[3]);
                ps.addBatch(); // collect all rows...
            }
            ps.executeBatch(); // ...and send them in one go
        }
    }
}