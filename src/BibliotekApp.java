import java.sql.*;
import java.util.Scanner;

public class BibliotekApp {
    private static final String DB_URL = "jdbc:mysql://127.0.0.1:3306/library_db?useSSL=false";
    private static final String DB_USER = "root";
    private static final String DB_PASS = "eld213";

    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);
        System.out.println("Välkommen till Bibliotekssystemet!");

        while (true) {
            System.out.println("\n=== MENY ===");
            System.out.println("1. Visa alla böcker");
            System.out.println("2. Visa alla medlemmar");
            System.out.println("3. Visa aktiva lån");
            System.out.println("4. Sök bok");
            System.out.println("5. Registrera lån");
            System.out.println("6. Återlämna bok");
            System.out.println("7. Böcker från ett år");
            System.out.println("0. Avsluta");
            System.out.print("Välj: ");

            int val = scanner.nextInt();
            scanner.nextLine();

            switch (val) {
                case 1 -> visaAllaBöcker();
                case 2 -> visaAllaMedlemmar();
                case 3 -> visaAktivaLån();
                case 4 -> {
                    System.out.print("Sökord: ");
                    sökBok(scanner.nextLine());
                }
                case 5 -> {
                    System.out.print("BokID: ");
                    int bokID = scanner.nextInt();
                    System.out.print("MedlemsID: ");
                    registreraLån(bokID, scanner.nextInt());
                }
                case 6 -> {
                    System.out.print("LånID: ");
                    återlämnaBok(scanner.nextInt());
                }
                case 7 -> {
                    System.out.print("År: ");
                    hittaBöckerFrånÅr(scanner.nextInt());
                }
                case 0 -> {
                    System.out.println("Hej då!");
                    scanner.close();
                    return;
                }
            }
        }
    }

    public static void visaAllaBöcker() {
        try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(
                "SELECT b.book_id, b.title, GROUP_CONCAT(a.name SEPARATOR ', ') AS authors, b.publication_year " +
                "FROM book b " +
                "LEFT JOIN bookauthor ba ON b.book_id = ba.book_id " +
                "LEFT JOIN author a ON ba.author_id = a.author_id " +
                "GROUP BY b.book_id ORDER BY b.title")) {

            System.out.println("\n=== ALLA BÖCKER ===");
            while (rs.next()) {
                System.out.printf("%d. %s (%s) - %d%n",
                    rs.getInt(1), rs.getString(2),
                    rs.getString(3) != null ? rs.getString(3) : "Okänd",
                    rs.getInt(4));
            }
        } catch (SQLException e) {
            System.err.println("Fel: " + e.getMessage());
        }
    }

    public static void visaAllaMedlemmar() {
        try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(
                "SELECT member_id, name, email, joined_date FROM librarymember ORDER BY name")) {

            System.out.println("\n=== ALLA MEDLEMMAR ===");
            while (rs.next()) {
                System.out.printf("%d. %s (%s) - Medlem sedan %s%n",
                    rs.getInt(1), rs.getString(2), rs.getString(3), rs.getDate(4));
            }
        } catch (SQLException e) {
            System.err.println("Fel: " + e.getMessage());
        }
    }

    public static void visaAktivaLån() {
        try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(
                "SELECT l.loan_id, b.title, m.name, l.loan_date, l.due_date " +
                "FROM loan l " +
                "JOIN book b ON l.book_id = b.book_id " +
                "JOIN librarymember m ON l.member_id = m.member_id " +
                "WHERE l.return_date IS NULL ORDER BY l.due_date")) {

            System.out.println("\n=== AKTIVA LÅN ===");
            while (rs.next()) {
                System.out.printf("Lån %d: %s (av %s) - Förfaller %s%n",
                    rs.getInt(1), rs.getString(2), rs.getString(3), rs.getDate(5));
            }
        } catch (SQLException e) {
            System.err.println("Fel: " + e.getMessage());
        }
    }

    public static void sökBok(String sökord) {
        try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
             PreparedStatement ps = conn.prepareStatement(
                "SELECT b.book_id, b.title, GROUP_CONCAT(a.name SEPARATOR ', ') AS authors, b.publication_year " +
                "FROM book b " +
                "LEFT JOIN bookauthor ba ON b.book_id = ba.book_id " +
                "LEFT JOIN author a ON ba.author_id = a.author_id " +
                "WHERE b.title LIKE ? GROUP BY b.book_id")) {

            ps.setString(1, "%" + sökord + "%");
            ResultSet rs = ps.executeQuery();

            System.out.println("\n=== SÖKRESULTAT ===");
            while (rs.next()) {
                System.out.printf("%d. %s (%s) - %d%n",
                    rs.getInt(1), rs.getString(2),
                    rs.getString(3) != null ? rs.getString(3) : "Okänd",
                    rs.getInt(4));
            }
        } catch (SQLException e) {
            System.err.println("Fel: " + e.getMessage());
        }
    }

    public static void hittaBöckerFrånÅr(int år) {
        try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
             PreparedStatement ps = conn.prepareStatement(
                "SELECT b.book_id, b.title, GROUP_CONCAT(a.name SEPARATOR ', ') AS authors " +
                "FROM book b " +
                "LEFT JOIN bookauthor ba ON b.book_id = ba.book_id " +
                "LEFT JOIN author a ON ba.author_id = a.author_id " +
                "WHERE b.publication_year = ? GROUP BY b.book_id")) {

            ps.setInt(1, år);
            ResultSet rs = ps.executeQuery();

            System.out.println("\n=== BÖCKER FRÅN " + år + " ===");
            while (rs.next()) {
                System.out.printf("%d. %s (%s)%n",
                    rs.getInt(1), rs.getString(2),
                    rs.getString(3) != null ? rs.getString(3) : "Okänd");
            }
        } catch (SQLException e) {
            System.err.println("Fel: " + e.getMessage());
        }
    }

    public static void registreraLån(int bokID, int medlemsID) {
        try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
             PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO loan (book_id, member_id, loan_date, due_date) " +
                "VALUES (?, ?, CURRENT_DATE, DATE_ADD(CURRENT_DATE, INTERVAL 30 DAY))")) {

            ps.setInt(1, bokID);
            ps.setInt(2, medlemsID);
            ps.executeUpdate();
            System.out.println("Lån registrerat!");
        } catch (SQLException e) {
            System.err.println("Fel: " + e.getMessage());
        }
    }

    public static void återlämnaBok(int lånID) {
        try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
             PreparedStatement ps = conn.prepareStatement(
                "UPDATE loan SET return_date = CURRENT_DATE WHERE loan_id = ?")) {

            ps.setInt(1, lånID);
            if (ps.executeUpdate() > 0) {
                System.out.println("Bok återlämnad!");
            } else {
                System.out.println("Hittade inget lån med det ID:t.");
            }
        } catch (SQLException e) {
            System.err.println("Fel: " + e.getMessage());
        }
    }
}
