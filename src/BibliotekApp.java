import java.sql.*;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Scanner;
import java.util.Set;
import java.text.Normalizer;
import java.util.Map;

public class BibliotekApp {

    // Standardanslutning (kan överskridas via miljövariabler eller programargument)
    private static final String DEFAULT_URL = "jdbc:mysql://127.0.0.1:3306/library_db?useUnicode=true&characterEncoding=UTF-8&serverTimezone=UTC&useSSL=false&allowPublicKeyRetrieval=true";
    private static final String DEFAULT_USER = "root";
    private static final String DEFAULT_PASS = "eld213"; // ÄNDRA vid behov

    private static String url;
    private static String user;
    private static String pass;
    private static Set<String> TABLES = new HashSet<>();
    private static Map<String,String> TABLE_MAP = new HashMap<>();
    private static boolean HAS_BOOKS, HAS_AUTHORS, HAS_BOOKAUTHOR, HAS_MEMBERS, HAS_LOANS;
    private static boolean HAS_SV_BÖCKER, HAS_SV_FÖRFATTARE, HAS_SV_MEDLEMMAR, HAS_SV_LÅN;
    // Resolved actual table names (lowercase)
    private static String TB_BOOKS, TB_AUTHORS, TB_BOOKAUTHOR, TB_MEMBERS, TB_LOANS;
    // Resolved column names (original-case from DB)
    private static String BK_ID, BK_TITLE, BK_GENRE, BK_AUTHOR, BK_YEAR;
    private static String AU_ID, AU_NAME;
    private static String BA_BOOK_ID, BA_AUTHOR_ID;
    // Member column names
    private static String MB_ID, MB_NAME, MB_EMAIL, MB_CITY, MB_JOINED;

    public static void main(String[] args) {
        // Tillåt override via miljövariabler eller argument
        url = getenvOr("DB_URL", args, 0, DEFAULT_URL);
        user = getenvOr("DB_USER", args, 1, DEFAULT_USER);
        pass = getenvOr("DB_PASS", args, 2, DEFAULT_PASS);

        // Försök ladda MySQL-drivern (valfritt, men bättre felmeddelande)
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            System.err.println("Varning: MySQL JDBC-driver saknas på classpath. Lägg till Connector/J-jaren.");
        }

        // Snabb anslutningstest och försök att rätta databasnamn om det saknas
        String originalUrl = url;
        try (Connection ignored = DriverManager.getConnection(url, user, pass)) {
            // OK
        } catch (SQLException e) {
            // MySQL: Unknown database -> felkod 1049; SQLState kan vara "42000" eller "3D000"
            String msg = e.getMessage() == null ? "" : e.getMessage().toLowerCase();
            if (msg.contains("unknown database") || "1049".equals(String.valueOf(e.getErrorCode())) || "3D000".equals(e.getSQLState())) {
                System.err.println("Observera: Databasen i URL:en hittades inte (" + e.getMessage() + "). Försöker vanliga varianter...");
                String[] candidates = new String[]{
                        "BibliotekÖvning",   // NFC Ö
                        "BibliotekO\u0308vning", // NFD O + ¨
                        "BibliotekOvning",   // Utan diakritik
                        "bibliotekövning",
                        "bibliotekovning",
                        "library_db"          // tidigare schema i ditt projekt
                };
                for (String cand : candidates) {
                    String candidateUrl = withDatabase(originalUrl, cand);
                    try (Connection test = DriverManager.getConnection(candidateUrl, user, pass)) {
                        url = candidateUrl;
                        System.out.println("Använder hittad databas: " + cand);
                        break;
                    } catch (SQLException ignore) {
                        // prova nästa
                    }
                }
            } else {
                System.err.println("Anslutningsfel: " + e.getMessage() + " (SQLState=" + e.getSQLState() + ", ErrorCode=" + e.getErrorCode() + ")");
            }
        }

        System.out.println("Aktiv JDBC-URL: " + url);

        // Upptäck vilka tabeller som finns och sätt flaggor
        initSchemaInfo();
        System.out.println("Tillgängliga tabeller: " + TABLES);

        Scanner scanner = new Scanner(System.in);
        boolean running = true;
        System.out.println("Välkommen till Bibliotekssystemet!");

        while (running) {
            visaMeny();
            int val = läsMenyVal(scanner);
            switch (val) {
                case 1 -> visaAllaBöcker();
                case 2 -> visaAllaMedlemmar();
                case 3 -> visaAktivaLån();
                case 4 -> {
                    System.out.print("Ange sökord för boktitel: ");
                    String sökord = scanner.nextLine();
                    sökBok(sökord);
                }
                case 5 -> {
                    System.out.print("BokID: ");
                    int bokID = läsInt(scanner);
                    System.out.print("MedlemsID: ");
                    int medlemsID = läsInt(scanner);
                    registreraLån(bokID, medlemsID);
                }
                case 6 -> {
                    System.out.print("LånID att återlämna: ");
                    int lånID = läsInt(scanner);
                    återlämnaBok(lånID);
                }
                case 7 -> {
                    System.out.print("Ange utgivningsår: ");
                    int år = läsInt(scanner);
                    hittaBöckerFrånÅr(år);
                }
                case 0 -> {
                    running = false;
                    System.out.println("Hej då!");
                }
                default -> System.out.println("Ogiltigt val!");
            }
        }
        scanner.close();
    }

    // Byt/ange databasen i en MySQL JDBC-URL utan att tappa parametrar
    private static String withDatabase(String jdbcUrl, String dbName) {
        if (jdbcUrl == null || !jdbcUrl.startsWith("jdbc:mysql://")) return jdbcUrl;
        int q = jdbcUrl.indexOf('?');
        String params = q >= 0 ? jdbcUrl.substring(q) : "";
        String base = q >= 0 ? jdbcUrl.substring(0, q) : jdbcUrl;
        int proto = base.indexOf("://");
        int slashAfterHost = base.indexOf('/', proto + 3);
        if (slashAfterHost < 0) {
            // ingen path – lägg till
            return base + "/" + dbName + params;
        } else {
            // ersätt allt efter första / (efter host:port) med dbName
            return base.substring(0, slashAfterHost + 1) + dbName + params;
        }
    }

    private static void visaMeny() {
        System.out.println("\n=== MENY ===");
        System.out.println("1. Visa alla böcker");
        System.out.println("2. Visa alla medlemmar" + (HAS_MEMBERS || HAS_SV_MEDLEMMAR ? "" : " (ej tillgänglig – tabell saknas)"));
        System.out.println("3. Visa aktiva lån" + ((HAS_LOANS && HAS_BOOKS && HAS_MEMBERS) || (HAS_SV_LÅN && HAS_SV_BÖCKER && HAS_SV_MEDLEMMAR) ? "" : " (ej tillgänglig – tabell(er) saknas)"));
        System.out.println("4. Sök bok (titel)");
        System.out.println("5. Registrera lån" + (HAS_LOANS || HAS_SV_LÅN ? "" : " (ej tillgänglig – tabell saknas)"));
        System.out.println("6. Återlämna bok" + (HAS_LOANS || HAS_SV_LÅN ? "" : " (ej tillgänglig – tabell saknas)"));
        System.out.println("7. Hitta böcker från ett år");
        System.out.println("0. Avsluta");
        System.out.print("Välj (siffra eller kommando, t.ex. '1' eller 'Visa alla böcker'): ");
    }

    // Del 2 - Uppgift 1
    public static void visaAllaBöcker() {
        String sql = null;
        // Välj SQL baserat på tabeller
        if (HAS_BOOKS) {
            if (!resolveBookColumns()) {
                System.out.println("Kunde inte hitta nödvändiga kolumner i bok-tabellen (id/titel). Kontrollera schema.");
                return;
            }
            String selId = "b." + bt(BK_ID) + " AS `BokID`";
            String selTitle = "b." + bt(BK_TITLE) + " AS `Titel`";
            String selGenre = BK_GENRE != null ? ("b." + bt(BK_GENRE) + " AS `Genre`") : ("'' AS `Genre`");
            String selYear = BK_YEAR != null ? ("b." + bt(BK_YEAR) + " AS `Utgivningsår`"
                    ) : ("0 AS `Utgivningsår`");
            if (HAS_AUTHORS && HAS_BOOKAUTHOR && resolveAuthorAndBAColumns()) {
                String selAuthor = AU_NAME != null ? (
                        "COALESCE(GROUP_CONCAT(DISTINCT a." + bt(AU_NAME) + " SEPARATOR ', '), " +
                                (BK_AUTHOR != null ? ("b." + bt(BK_AUTHOR)) : "''") + ") AS `Författare`") :
                        ((BK_AUTHOR != null ? ("b." + bt(BK_AUTHOR)) : "''") + " AS `Författare`");
                String yearExpr = BK_YEAR != null ? ("b." + bt(BK_YEAR)) : "0";
                sql = "SELECT " + selId + ", " + selTitle + ", " + selAuthor + ", " + selGenre + ", " + selYear +
                        " FROM " + bt(TB_BOOKS) + " b " +
                        " LEFT JOIN " + bt(TB_BOOKAUTHOR) + " ba ON ba." + bt(BA_BOOK_ID) + " = b." + bt(BK_ID) +
                        (AU_ID != null ? (" LEFT JOIN " + bt(TB_AUTHORS) + " a ON a." + bt(AU_ID) + " = ba." + bt(BA_AUTHOR_ID)) : "") +
                        " GROUP BY b." + bt(BK_ID) + ", b." + bt(BK_TITLE) + (BK_GENRE != null ? (", b." + bt(BK_GENRE)) : "") + ", " + yearExpr +
                        " ORDER BY b." + bt(BK_TITLE);
            } else {
                String selAuthor = BK_AUTHOR != null ? ("b." + bt(BK_AUTHOR) + " AS `Författare`") : ("'' AS `Författare`");
                sql = "SELECT " + selId + ", " + selTitle + ", " + selAuthor + ", " + selGenre + ", " + selYear +
                        " FROM " + bt(TB_BOOKS) + " b ORDER BY b." + bt(BK_TITLE);
            }
        } else if (HAS_SV_BÖCKER) {
            if (HAS_SV_FÖRFATTARE) {
                sql = "SELECT b.`BokID`, b.`Titel`, f.`Namn` AS `Författare`, b.`Genre`, b.`Utgivningsår` " +
                        "FROM `Böcker` b INNER JOIN `Författare` f ON b.`FörfattarID` = f.`FörfattarID` ORDER BY b.`Titel`";
            } else {
                sql = "SELECT b.`BokID` AS `BokID`, b.`Titel` AS `Titel`, '' AS `Författare`, b.`Genre` AS `Genre`, b.`Utgivningsår` AS `Utgivningsår` " +
                        "FROM `Böcker` b ORDER BY b.`Titel`";
            }
        } else {
            System.out.println("Hittade ingen tabell för böcker. Finns 'books' eller 'Böcker' i databasen?");
            return;
        }


        try (Connection conn = getConnection(); Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            System.out.println("\n=== ALLA BÖCKER ===");
            System.out.printf("%-6s | %-40s | %-25s | %-15s | %-5s%n", "BokID", "Titel", "Författare", "Genre", "År");
            System.out.println("-".repeat(6) + "-+-" + "-".repeat(40) + "-+-" + "-".repeat(25) + "-+-" + "-".repeat(15) + "-+-" + "-".repeat(5));
            while (rs.next()) {
                int id = rs.getInt("BokID");
                String titel = rs.getString("Titel");
                String författare = rs.getString("Författare");
                String genre = rs.getString("Genre");
                int år = rs.getInt("Utgivningsår");
                System.out.printf("%-6d | %-40s | %-25s | %-15s | %-5d%n", id, nullSafe(titel), nullSafe(författare), nullSafe(genre), år);
            }
        } catch (SQLException e) {
            System.err.println("Fel: " + e.getMessage());
        }
    }

    // Del 2 - Uppgift 2
    public static void visaAllaMedlemmar() {
        String sql = null;
        if (HAS_MEMBERS) {
            if (!resolveMemberColumns()) {
                System.out.println("Kunde inte hitta nödvändiga kolumner i members-tabellen. Kontrollera schema.");
                return;
            }
            String selId = "`" + MB_ID + "` AS `MedlemsID`";
            String selName = "`" + MB_NAME + "` AS `Namn`";
            String selEmail = MB_EMAIL != null ? ("COALESCE(`" + MB_EMAIL + "`, '') AS `Email`") : ("'' AS `Email`");
            String selCity = MB_CITY != null ? ("COALESCE(`" + MB_CITY + "`, '') AS `Stad`") : ("'' AS `Stad`");
            String selJoined = MB_JOINED != null ? ("COALESCE(`" + MB_JOINED + "`, NULL) AS `Medlemsdatum`") : ("NULL AS `Medlemsdatum`");
            // Use the resolved table name
            sql = "SELECT " + selId + ", " + selName + ", " + selEmail + ", " + selCity + ", " + selJoined + " FROM " + bt(TB_MEMBERS) + " ORDER BY `" + MB_NAME + "`";
        } else if (HAS_SV_MEDLEMMAR) {
            sql = "SELECT `MedlemsID`, `Namn`, `Email`, `Stad`, `Medlemsdatum` FROM `Medlemmar` ORDER BY `Namn`";
        } else {
            System.out.println("Funktionen kräver en 'members' (eller 'Medlemmar') tabell. Skapa tabellen för att använda detta val.");
            return;
        }

        try (Connection conn = getConnection(); Statement stmt = conn.createStatement()) {
            // DEBUG: print constructed SQL to diagnose syntax issues
            System.out.println("DEBUG MEMBERS SQL: " + sql);
            try (ResultSet rs = stmt.executeQuery(sql)) {
                System.out.println("\n=== ALLA MEDLEMMAR ===");
                System.out.printf("%-9s | %-30s | %-30s | %-20s | %-12s%n", "MedlemsID", "Namn", "Email", "Stad", "Medlemsdatum");
                System.out.println("-".repeat(9) + "-+-" + "-".repeat(30) + "-+-" + "-".repeat(30) + "-+-" + "-".repeat(20) + "-+-" + "-".repeat(12));
                while (rs.next()) {
                    int id = rs.getInt("MedlemsID");
                    String namn = rs.getString("Namn");
                    String email = rs.getString("Email");
                    String stad = rs.getString("Stad");
                    Date medlemsdatum = rs.getDate("Medlemsdatum");
                    System.out.printf("%-9d | %-30s | %-30s | %-20s | %-12s%n", id, nullSafe(namn), nullSafe(email), nullSafe(stad), medlemsdatum);
                }
            }
        } catch (SQLException e) {
            System.err.println("Fel: " + e.getMessage());
        }
    }

    // Del 2 - Uppgift 3
    public static void visaAktivaLån() {
        String sql = null;
        if (HAS_LOANS && HAS_BOOKS && HAS_MEMBERS) {
            // Resolve book columns first to ensure BK_ID is set
            if (!resolveBookColumns()) {
                System.out.println("Kunde inte hitta nödvändiga kolumner i bok-tabellen. Kontrollera schema.");
                return;
            }
            // Use resolved column name, fallback to "book_id" (not "id")
            String bookIdCol = BK_ID != null ? BK_ID : "book_id";
            sql = "SELECT l.`loan_id` AS `LånID`, b.`title` AS `Titel`, m.`name` AS `Medlem`, l.`loan_date` AS `Lånedatum`, l.`due_date` AS `Förfallodatum` " +
                    "FROM " + bt(TB_LOANS) + " l INNER JOIN " + bt(TB_BOOKS) + " b ON l.`book_id` = b.`" + bookIdCol + "` INNER JOIN " + bt(TB_MEMBERS) + " m ON l.`member_id` = m.`member_id` " +
                     "WHERE l.`return_date` IS NULL ORDER BY l.`due_date`";
         } else if (HAS_SV_LÅN && HAS_SV_BÖCKER && HAS_SV_MEDLEMMAR) {
             sql = "SELECT l.`LånID`, b.`Titel`, m.`Namn` AS `Medlem`, l.`Lånedatum`, l.`Förfallodatum` FROM `Lån` l " +
                     "INNER JOIN `Böcker` b ON l.`BokID` = b.`BokID` INNER JOIN `Medlemmar` m ON l.`MedlemsID` = m.`MedlemsID` " +
                     "WHERE l.`Återlämningsdatum` IS NULL ORDER BY l.`Förfallodatum`";
         } else {
             System.out.println("Funktionen kräver tabellerna 'loans', 'books' och 'members' (eller svenska motsvarigheter). Skapa tabellerna för att använda detta val.");
             return;
         }

        try (Connection conn = getConnection(); Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            System.out.println("\n=== AKTIVA LÅN ===");
            System.out.printf("%-6s | %-40s | %-25s | %-12s | %-12s%n", "LånID", "Boktitel", "Medlem", "Lånedatum", "Förfallodatum");
            System.out.println("-".repeat(6) + "-+-" + "-".repeat(40) + "-+-" + "-".repeat(25) + "-+-" + "-".repeat(12) + "-+-" + "-".repeat(12));
            while (rs.next()) {
                int lånID = rs.getInt("LånID");
                String titel = rs.getString("Titel");
                String medlem = rs.getString("Medlem");
                Date lånedatum = rs.getDate("Lånedatum");
                Date förfallo = rs.getDate("Förfallodatum");
                System.out.printf("%-6d | %-40s | %-25s | %-12s | %-12s%n", lånID, nullSafe(titel), nullSafe(medlem), lånedatum, förfallo);
            }
        } catch (SQLException e) {
            System.err.println("Fel: " + e.getMessage());
        }
    }

    // Del 3 - Uppgift 4
    public static void sökBok(String sökord) {
        String sql = null;
        boolean usePrepared = false;
        if (HAS_BOOKS) {
            if (!resolveBookColumns()) {
                System.out.println("Kunde inte hitta nödvändiga kolumner i bok-tabellen (id/titel). Kontrollera schema.");
                return;
            }
            String titleCond = "b." + bt(BK_TITLE) + " LIKE ?";
            String selId = "b." + bt(BK_ID) + " AS `BokID`";
            String selTitle = "b." + bt(BK_TITLE) + " AS `Titel`";
            String selGenre = BK_GENRE != null ? ("b." + bt(BK_GENRE) + " AS `Genre`") : ("'' AS `Genre`");
            String selYear = BK_YEAR != null ? ("b." + bt(BK_YEAR) + " AS `Utgivningsår`"
                    ) : ("0 AS `Utgivningsår`");
            if (HAS_AUTHORS && HAS_BOOKAUTHOR && resolveAuthorAndBAColumns()) {
                String selAuthor = AU_NAME != null ? (
                        "COALESCE(GROUP_CONCAT(DISTINCT a." + bt(AU_NAME) + " SEPARATOR ', '), " +
                                (BK_AUTHOR != null ? ("b." + bt(BK_AUTHOR)) : "''") + ") AS `Författare`") :
                        ((BK_AUTHOR != null ? ("b." + bt(BK_AUTHOR)) : "''") + " AS `Författare`");
                sql = "SELECT " + selId + ", " + selTitle + ", " + selAuthor + ", " + selGenre + ", " + selYear +
                        " FROM " + bt(TB_BOOKS) + " b " +
                        " LEFT JOIN " + bt(TB_BOOKAUTHOR) + " ba ON ba." + bt(BA_BOOK_ID) + " = b." + bt(BK_ID) +
                        (AU_ID != null ? (" LEFT JOIN " + bt(TB_AUTHORS) + " a ON a." + bt(AU_ID) + " = ba." + bt(BA_AUTHOR_ID)) : "") +
                        " WHERE " + titleCond +
                        " GROUP BY b." + bt(BK_ID) + ", b." + bt(BK_TITLE) + (BK_GENRE != null ? (", b." + bt(BK_GENRE)) : "") + ", " + bt(BK_YEAR) +
                        " ORDER BY b." + bt(BK_TITLE);
                usePrepared = true;
            } else {
                String selAuthor = BK_AUTHOR != null ? ("b." + bt(BK_AUTHOR) + " AS `Författare`") : ("'' AS `Författare`");
                sql = "SELECT " + selId + ", " + selTitle + ", " + selAuthor + ", " + selGenre + ", " + selYear +
                        " FROM " + bt(TB_BOOKS) + " b WHERE " + titleCond + " ORDER BY b." + bt(BK_TITLE);
                usePrepared = true;
            }
        } else if (HAS_SV_BÖCKER) {
            if (HAS_SV_FÖRFATTARE) {
                sql = "SELECT b.`BokID`, b.`Titel`, f.`Namn` AS `Författare`, b.`Genre`, b.`Utgivningsår` FROM `Böcker` b INNER JOIN `Författare` f ON b.`FörfattarID` = f.`FörfattarID` WHERE b.`Titel` LIKE ? ORDER BY b.`Titel`";
                usePrepared = true;
            } else {
                sql = "SELECT b.`BokID` AS `BokID`, b.`Titel` AS `Titel`, '' AS `Författare`, b.`Genre` AS `Genre`, b.`Utgivningsår` AS `Utgivningsår` FROM `Böcker` b WHERE b.`Titel` LIKE ? ORDER BY b.`Titel`";
                usePrepared = true;
            }
        } else {
            System.out.println("Hittade ingen tabell för böcker. Finns 'books' eller 'Böcker' i databasen?");
            return;
        }

        try (Connection conn = getConnection()) {
            if (usePrepared) {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setString(1, "%" + sökord + "%");
                    try (ResultSet rs = ps.executeQuery()) {
                        System.out.println("\n=== SÖKRESULTAT BÖCKER (titel innehåller '" + sökord + "') ===");
                        System.out.printf("%-6s | %-40s | %-25s | %-15s | %-5s%n", "BokID", "Titel", "Författare", "Genre", "År");
                        System.out.println("-".repeat(6) + "-+-" + "-".repeat(40) + "-+-" + "-".repeat(25) + "-+-" + "-".repeat(15) + "-+-" + "-".repeat(5));
                        while (rs.next()) {
                            int id = rs.getInt("BokID");
                            String titel = rs.getString("Titel");
                            String författare = rs.getString("Författare");
                            String genre = rs.getString("Genre");
                            int år = rs.getInt("Utgivningsår");
                            System.out.printf("%-6d | %-40s | %-25s | %-15s | %-5d%n", id, nullSafe(titel), nullSafe(författare), nullSafe(genre), år);
                        }
                    }
                }
            } else {
                try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
                    System.out.println("\n=== SÖKRESULTAT BÖCKER (titel innehåller '" + sökord + "') ===");
                    System.out.printf("%-6s | %-40s | %-25s | %-15s | %-5s%n", "BokID", "Titel", "Författare", "Genre", "År");
                    System.out.println("-".repeat(6) + "-+-" + "-".repeat(40) + "-+-" + "-".repeat(25) + "-+-" + "-".repeat(15) + "-+-" + "-".repeat(5));
                    while (rs.next()) {
                        int id = rs.getInt("BokID");
                        String titel = rs.getString("Titel");
                        String författare = rs.getString("Författare");
                        String genre = rs.getString("Genre");
                        int år = rs.getInt("Utgivningsår");
                        System.out.printf("%-6d | %-40s | %-25s | %-15s | %-5d%n", id, nullSafe(titel), nullSafe(författare), nullSafe(genre), år);
                    }
                }
            }
        } catch (SQLException e) {
            System.err.println("Fel: " + e.getMessage());
        }
    }

    // Del 3 - Uppgift 5
    public static void hittaBöckerFrånÅr(int år) {
        String sql = null;
        boolean usePrepared = false;
        if (HAS_BOOKS) {
            if (!resolveBookColumns()) {
                System.out.println("Kunde inte hitta nödvändiga kolumner i bok-tabellen (id/titel). Kontrollera schema.");
                return;
            }
            String selId = "b." + bt(BK_ID) + " AS `BokID`";
            String selTitle = "b." + bt(BK_TITLE) + " AS `Titel`";
            String selGenre = BK_GENRE != null ? ("b." + bt(BK_GENRE) + " AS `Genre`") : ("'' AS `Genre`");
            String selYear = BK_YEAR != null ? ("b." + bt(BK_YEAR) + " AS `Utgivningsår`"
                    ) : ("0 AS `Utgivningsår`");
            String yearExpr = BK_YEAR != null ? ("b." + bt(BK_YEAR)) : "0";
            if (HAS_AUTHORS && HAS_BOOKAUTHOR && resolveAuthorAndBAColumns()) {
                String selAuthor = AU_NAME != null ? (
                        "COALESCE(GROUP_CONCAT(DISTINCT a." + bt(AU_NAME) + " SEPARATOR ', '), " +
                                (BK_AUTHOR != null ? ("b." + bt(BK_AUTHOR)) : "''") + ") AS `Författare`") :
                        ((BK_AUTHOR != null ? ("b." + bt(BK_AUTHOR)) : "''") + " AS `Författare`");
                sql = "SELECT " + selId + ", " + selTitle + ", " + selAuthor + ", " + selGenre + ", " + selYear +
                        " FROM " + bt(TB_BOOKS) + " b " +
                        " LEFT JOIN " + bt(TB_BOOKAUTHOR) + " ba ON ba." + bt(BA_BOOK_ID) + " = b." + bt(BK_ID) +
                        (AU_ID != null ? (" LEFT JOIN " + bt(TB_AUTHORS) + " a ON a." + bt(AU_ID) + " = ba." + bt(BA_AUTHOR_ID)) : "") +
                        " WHERE " + yearExpr + " = ? " +
                        " GROUP BY b." + bt(BK_ID) + ", b." + bt(BK_TITLE) + (BK_GENRE != null ? (", b." + bt(BK_GENRE)) : "") + ", " + yearExpr +
                        " ORDER BY b." + bt(BK_TITLE);
                usePrepared = true;
            } else {
                String selAuthor = BK_AUTHOR != null ? ("b." + bt(BK_AUTHOR) + " AS `Författare`") : ("'' AS `Författare`");
                sql = "SELECT " + selId + ", " + selTitle + ", " + selAuthor + ", " + selGenre + ", " + selYear +
                        " FROM " + bt(TB_BOOKS) + " b WHERE " + yearExpr + " = ? ORDER BY b." + bt(BK_TITLE);
                usePrepared = true;
            }
        } else if (HAS_SV_BÖCKER) {
            if (HAS_SV_FÖRFATTARE) {
                sql = "SELECT b.`BokID`, b.`Titel`, f.`Namn` AS `Författare`, b.`Genre`, b.`Utgivningsår` FROM `Böcker` b INNER JOIN `Författare` f ON b.`FörfattarID` = f.`FörfattarID` WHERE b.`Utgivningsår` = ? ORDER BY b.`Titel`";
                usePrepared = true;
            } else {
                sql = "SELECT b.`BokID` AS `BokID`, b.`Titel` AS `Titel`, '' AS `Författare`, b.`Genre` AS `Genre`, b.`Utgivningsår` AS `Utgivningsår` FROM `Böcker` b WHERE b.`Utgivningsår` = ? ORDER BY b.`Titel`";
                usePrepared = true;
            }
        } else {
            System.out.println("Hittade ingen tabell för böcker. Finns 'books' eller 'Böcker' i databasen?");
            return;
        }

        try (Connection conn = getConnection()) {
            if (usePrepared) {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, år);
                    try (ResultSet rs = ps.executeQuery()) {
                        System.out.println("\n=== BÖCKER FRÅN ÅR " + år + " ===");
                        System.out.printf("%-6s | %-40s | %-25s | %-15s | %-5s%n", "BokID", "Titel", "Författare", "Genre", "År");
                        System.out.println("-".repeat(6) + "-+-" + "-".repeat(40) + "-+-" + "-".repeat(25) + "-+-" + "-".repeat(15) + "-+-" + "-".repeat(5));
                        while (rs.next()) {
                            int id = rs.getInt("BokID");
                            String titel = rs.getString("Titel");
                            String författare = rs.getString("Författare");
                            String genre = rs.getString("Genre");
                            int utgÅr = rs.getInt("Utgivningsår");
                            System.out.printf("%-6d | %-40s | %-25s | %-15s | %-5d%n", id, nullSafe(titel), nullSafe(författare), nullSafe(genre), utgÅr);
                        }
                    }
                }
            } else {
                try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
                    System.out.println("\n=== BÖCKER FRÅN ÅR " + år + " ===");
                    System.out.printf("%-6s | %-40s | %-25s | %-15s | %-5s%n", "BokID", "Titel", "Författare", "Genre", "År");
                    System.out.println("-".repeat(6) + "-+-" + "-".repeat(40) + "-+-" + "-".repeat(25) + "-+-" + "-".repeat(15) + "-+-" + "-".repeat(5));
                    while (rs.next()) {
                        int id = rs.getInt("BokID");
                        String titel = rs.getString("Titel");
                        String författare = rs.getString("Författare");
                        String genre = rs.getString("Genre");
                        int utgÅr = rs.getInt("Utgivningsår");
                        System.out.printf("%-6d | %-40s | %-25s | %-15s | %-5d%n", id, nullSafe(titel), nullSafe(författare), nullSafe(genre), utgÅr);
                    }
                }
            }
        } catch (SQLException e) {
            System.err.println("Fel: "+ e.getMessage());
        }
    }

    // Del 4 - Uppgift 6
    public static void registreraLån(int bokID, int medlemsID) {
        if (!(HAS_LOANS || HAS_SV_LÅN)) {
            System.out.println("Funktionen kräver en 'loans' (eller 'Lån') tabell. Skapa tabellen för att använda detta val.");
            return;
        }
        String sql = HAS_LOANS
                ? ("INSERT INTO " + bt(TB_LOANS) + " (`book_id`, `member_id`, `loan_date`, `due_date`) VALUES (?, ?, CURRENT_DATE, DATE_ADD(CURRENT_DATE, INTERVAL 30 DAY))")
                : "INSERT INTO `Lån` (`BokID`, `MedlemsID`, `Lånedatum`, `Förfallodatum`) VALUES (?, ?, CURRENT_DATE, DATE_ADD(CURRENT_DATE, INTERVAL 30 DAY))";

        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, bokID);
            ps.setInt(2, medlemsID);
            int rows = ps.executeUpdate();
            if (rows == 1) {
                System.out.println("Lån registrerat: bok " + bokID + " till medlem " + medlemsID + ".");
            } else {
                System.out.println("Inget lån registrerades (rader: " + rows + ").");
            }
        } catch (SQLException e) {
            System.err.println("Fel: "+ e.getMessage());
        }
    }

    // Del 4 - Uppgift 7
    public static void återlämnaBok(int lånID) {
        if (!(HAS_LOANS || HAS_SV_LÅN)) {
            System.out.println("Funktionen kräver en 'loans' (eller 'Lån') tabell. Skapa tabellen för att använda detta val.");
            return;
        }
        String sql = HAS_LOANS
                ? ("UPDATE " + bt(TB_LOANS) + " SET `return_date` = CURRENT_DATE WHERE `loan_id` = ?")
                : "UPDATE `Lån` SET `Återlämningsdatum` = CURRENT_DATE WHERE `LånID` = ?";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, lånID);
            int rows = ps.executeUpdate();
            if (rows == 1) {
                System.out.println("Lån " + lånID + " markerat som återlämnat.");
            } else if (rows == 0) {
                System.out.println("Hittade inget lån med LånID=" + lånID + ".");
            } else {
                System.out.println("Varning: fler än en rad uppdaterades (" + rows + ").");
            }
        } catch (SQLException e) {
            System.err.println("Fel: "+ e.getMessage());
        }
    }

    // Hjälpmetoder
    private static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(url, user, pass);
    }

    private static void initSchemaInfo() {
        TABLES.clear();
        TABLE_MAP.clear();
         try (Connection conn = getConnection()) {
             DatabaseMetaData md = conn.getMetaData();
             try (ResultSet rs = md.getTables(conn.getCatalog(), null, "%", new String[]{"TABLE"})) {
                 while (rs.next()) {
                     String tn = rs.getString("TABLE_NAME");
                     if (tn != null) {
                        TABLES.add(tn.toLowerCase());
                        TABLE_MAP.put(tn.toLowerCase(), tn);
                     }
                 }
             }
            // Sätt flaggor (engelska) med verkliga tabellnamn
            TB_BOOKS = resolveTable("books", "book", "Book", "BOOKS", "BOOK", "böcker", "bocker");
            TB_AUTHORS = resolveTable("authors", "author", "Author", "AUTHORS", "AUTHOR", "författare");
            TB_BOOKAUTHOR = resolveTable("bookauthor", "book_author", "BookAuthor", "BOOKAUTHOR", "BOOK_AUTHOR", "booksauthors", "book_authors");
            TB_MEMBERS = resolveTable("members", "member", "Members", "Member", "MEDLEMMERS", "MEDLEMMER", "medlemmar", "librarymember");
            TB_LOANS = resolveTable("loans", "loan", "Loans", "Loan", "Lån", "Lan");

            HAS_BOOKS = TB_BOOKS != null;
            HAS_AUTHORS = TB_AUTHORS != null;
            HAS_BOOKAUTHOR = TB_BOOKAUTHOR != null;
            HAS_MEMBERS = TB_MEMBERS != null;
            HAS_LOANS = TB_LOANS != null;

            // Svenska
            HAS_SV_BÖCKER = TABLES.contains("böcker");
            HAS_SV_FÖRFATTARE = TABLES.contains("författare");
            HAS_SV_MEDLEMMAR = TABLES.contains("medlemmar");
            HAS_SV_LÅN = TABLES.contains("lån");
         } catch (SQLException e) {
             System.err.println("Kunde inte läsa schemainfo: " + e.getMessage());
         }
    }

    private static boolean hasAny(String... names) {
        for (String n : names) {
            if (TABLES.contains(n)) return true;
        }
        return false;
    }

    private static String resolveTable(String... candidates) {
        for (String c : candidates) {
            if (c == null) continue;
            String key = c.toLowerCase();
            if (TABLES.contains(key)) return TABLE_MAP.get(key);
        }
        return null;
    }

    private static String bt(String name) {
        return "`" + name + "`";
    }

    private static boolean resolveBookColumns() {
        if (TB_BOOKS == null) return false;
        try (Connection conn = getConnection()) {
            Map<String,String> cols = getColumnMap(conn, TB_BOOKS);
            BK_ID = firstExisting(cols, "id", "book_id", "BokID");
            BK_TITLE = firstExisting(cols, "title", "Titel");
            BK_GENRE = firstExisting(cols, "genre", "Genre");
            BK_AUTHOR = firstExisting(cols, "author", "Author", "Författare", "forfattare");
            BK_YEAR = firstExisting(cols, "published_year", "publication_year", "year", "Utgivningsår", "utgivningsar");
            return BK_ID != null && BK_TITLE != null;
        } catch (SQLException e) {
            System.err.println("Kunde inte läsa kolumner för tabell " + TB_BOOKS + ": " + e.getMessage());
            return false;
        }
    }

    private static boolean resolveAuthorAndBAColumns() {
        if (TB_BOOKAUTHOR == null || TB_AUTHORS == null) return false;
        try (Connection conn = getConnection()) {
            Map<String,String> bac = getColumnMap(conn, TB_BOOKAUTHOR);
            Map<String,String> auc = getColumnMap(conn, TB_AUTHORS);
            BA_BOOK_ID = firstExisting(bac, "book_id", "BokID", "id");
            BA_AUTHOR_ID = firstExisting(bac, "author_id", "AuthorID", "id");
            AU_ID = firstExisting(auc, "author_id", "id", "AuthorID");
            AU_NAME = firstExisting(auc, "name", "Namn", "Name");
            return BA_BOOK_ID != null && BA_AUTHOR_ID != null; // AU_NAME may be null (fallback to book.author)
        } catch (SQLException e) {
            System.err.println("Kunde inte läsa kolumner för tabeller " + TB_BOOKAUTHOR + "/" + TB_AUTHORS + ": " + e.getMessage());
            return false;
        }
    }

    private static boolean resolveMemberColumns() {
        if (TB_MEMBERS == null) return false;
        try (Connection conn = getConnection()) {
            Map<String,String> cols = getColumnMap(conn, TB_MEMBERS);
            MB_ID = firstExisting(cols, "member_id", "id", "MedlemsID");
            MB_NAME = firstExisting(cols, "name", "namn", "full_name", "fullname");
            MB_EMAIL = firstExisting(cols, "email", "e-mail", "mail");
            MB_CITY = firstExisting(cols, "city", "stad", "town");
            MB_JOINED = firstExisting(cols, "joined_date", "signup_date", "created_at", "medlemsdatum", "createdon");
            return MB_ID != null && MB_NAME != null;
        } catch (SQLException e) {
            System.err.println("Kunde inte läsa kolumner för tabell " + TB_MEMBERS + ": " + e.getMessage());
            return false;
        }
    }

    private static Map<String,String> getColumnMap(Connection conn, String tableName) throws SQLException {
        Map<String,String> map = new HashMap<>();
        DatabaseMetaData md = conn.getMetaData();
        try (ResultSet rs = md.getColumns(conn.getCatalog(), null, tableName, "%")) {
            while (rs.next()) {
                String cn = rs.getString("COLUMN_NAME");
                if (cn != null) map.put(cn.toLowerCase(), cn);
            }
        }
        return map;
    }

    private static String firstExisting(Map<String,String> cols, String... candidates) {
        for (String c : candidates) {
            if (c == null) continue;
            String got = cols.get(c.toLowerCase());
            if (got != null) return got;
        }
        return null;
    }

    private static String getenvOr(String key, String[] args, int idx, String def) {
        String v = System.getenv(key);
        if (v != null && !v.isBlank()) return v;
        if (args != null && args.length > idx && args[idx] != null && !args[idx].isBlank()) return args[idx];
        return def;
    }

    private static int läsInt(Scanner scanner) {
        while (!scanner.hasNextInt()) {
            System.out.print("Ange ett nummer: ");
            scanner.next();
        }
        int val = scanner.nextInt();
        scanner.nextLine(); // rensa newline
        return val;
    }

    private static String nullSafe(String s) {
        return s == null ? "" : s;
    }

    // Nytt: Läs menyval – accepterar både siffra och textkommandon (svenska/engelska)
    private static int läsMenyVal(Scanner scanner) {
        String input = scanner.nextLine();
        if (input == null) return -1;
        input = input.trim();
        if (input.isEmpty()) return -1;
        // prova siffra först
        try {
            return Integer.parseInt(input);
        } catch (NumberFormatException ignored) {}

        String key = normalize(input);
        // Snabba genvägar: hantera uppgift 4 (sök) in-line, t.ex. "sök harry" eller "search harry"
        if (key.startsWith("sok ") || key.startsWith("sokbok ") || key.startsWith("search ") || key.startsWith("searchbook ") || key.startsWith("find ")) {
            return 4;
        }
        // Mappning av vanliga fraser
        switch (key) {
            case "visaallabocker", "visabocker", "bocker", "showallbooks", "showbooks", "listbooks", "books", "visa alla bocker", "visa bocker" -> {
                return 1;
            }
            case "visaallamedlemmar", "medlemmar", "members", "showmembers", "listmembers" -> {
                return 2;
            }
            case "visaaktivalan", "aktivalan", "lan", "loans", "activeloans", "showloans", "showactiveloans" -> {
                return 3;
            }
            case "sok", "sokbok", "search", "searchbook", "find" -> {
                return 4;
            }
            case "registreralan", "lanabok", "registerloan", "borrowbook", "lendbook" -> {
                return 5;
            }
            case "aterlamnabok", "lamnatillbaka", "returnbook", "return" -> {
                return 6;
            }
            case "hittabockerfranetttar", "bockerar", "booksfromyear", "booksyear" -> {
                return 7;
            }
            case "avsluta", "exit", "quit", "q" -> {
                return 0;
            }
            default -> {
                System.out.println("Ogiltigt val: '" + input + "'. Ange en siffra (0-7) eller ett kommando som 'Visa alla böcker'.");
                return -1;
            }
        }
    }

    private static String normalize(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFD);
        // ta bort diakritiska tecken
        n = n.replaceAll("\\p{M}+", "");
        // ta bort icke bokstav/siffra (behåll mellanslag) och normalisera
        n = n.toLowerCase().replaceAll("[^a-z0-9 ]", "").replaceAll("\\s+", "").trim();
        return n;
    }
}
