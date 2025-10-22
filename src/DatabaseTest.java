import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public class DatabaseTest {
    public static void main(String[] args) {
        // Skapa anslutningsinformation (kan ändras via miljövariabler/argument)
        String defaultUrl = "jdbc:mysql://127.0.0.1:3306/library_db?useUnicode=true&characterEncoding=UTF-8&serverTimezone=UTC&useSSL=false&allowPublicKeyRetrieval=true";
        String defaultUser = "root";
        String defaultPass = "eld213"; // ÄNDRA vid behov

        String url = System.getenv("DB_URL") != null ? System.getenv("DB_URL") : (args.length > 0 ? args[0] : defaultUrl);
        String user = System.getenv("DB_USER") != null ? System.getenv("DB_USER") : (args.length > 1 ? args[1] : defaultUser);
        String password = System.getenv("DB_PASS") != null ? System.getenv("DB_PASS") : (args.length > 2 ? args[2] : defaultPass);

        try {
            // Ladda för säkerhets skull MySQL-drivern om den finns på classpath
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            System.err.println("Varning: MySQL JDBC-driver saknas på classpath. Lägg till Connector/J-jaren.");
        }

        // Försök ansluta
        try (Connection conn = DriverManager.getConnection(url, user, password)) {
            System.out.println("Anslutning lyckades!");
        } catch (SQLException e) {
            System.err.println("Anslutning misslyckades: " + e.getMessage() +
                    " (SQLState=" + e.getSQLState() + ", ErrorCode=" + e.getErrorCode() + ")");
        }
    }
}
