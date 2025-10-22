import java.sql.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public class Main {
    public static void main(String[] args) {

        System.out.println("Hello and welcome!");

        // Defaults (you provided: jdbc:mysql://127.0.0.1:3306/?user=root password=eld213)
        String defaultUrl = "jdbc:mysql://localhost:3306/library_db";
        String defaultUser = "root";
        String defaultPass = "eld213";

        // Allow overriding via environment variables DB_URL / DB_USER / DB_PASS or command-line args
        String url = System.getenv("DB_URL") != null ? System.getenv("DB_URL") : (args.length > 0 ? args[0] : defaultUrl);
        String username = System.getenv("DB_USER") != null ? System.getenv("DB_USER") : (args.length > 1 ? args[1] : defaultUser);
        String password = System.getenv("DB_PASS") != null ? System.getenv("DB_PASS") : (args.length > 2 ? args[2] : defaultPass);

        ArrayList<Book> bookList = new ArrayList<>();

        // Try to hint if the JDBC driver is missing
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            System.err.println("Warning: MySQL JDBC driver class 'com.mysql.cj.jdbc.Driver' not found on classpath.\n" +
                    "Please add the MySQL Connector/J jar to your classpath (e.g. put it in a 'lib' folder and run java with -cp).\n" +
                    "See instructions in the assistant's message.");
        }

        // Use try-with-resources so resources are closed automatically
        try (Connection conn = DriverManager.getConnection(url, username, password)) {

            // Discover a table name that looks like a Book table (case-insensitive)
            DatabaseMetaData dbm = conn.getMetaData();
            String foundTable = null;
            try (ResultSet tables = dbm.getTables(null, null, "%book%", new String[]{"TABLE"})) {
                while (tables.next()) {
                    String tname = tables.getString("TABLE_NAME");
                    if (tname != null && tname.toLowerCase().contains("book")) {
                        foundTable = tname;
                        break;
                    }
                }
            }

            if (foundTable == null) {
                // fallback guesses
                for (String guess : Arrays.asList("books", "book", "Books", "Book")) {
                    try (Statement s = conn.createStatement()) {
                        s.executeQuery("SELECT * FROM `" + guess + "` LIMIT 1");
                        foundTable = guess;
                        break;
                    } catch (SQLException ignored) {
                    }
                }
            }

            if (foundTable == null) {
                System.err.println("Could not locate a table with 'book' in the name. Please confirm your schema and table name(s).\n" +
                        "Available tables (sample):");
                try (ResultSet allTables = dbm.getTables(null, null, "%", new String[]{"TABLE"})) {
                    int count = 0;
                    while (allTables.next() && count < 50) {
                        System.err.println(" - " + allTables.getString("TABLE_NAME"));
                        count++;
                    }
                }
                return;
            }

            // Now run query against the discovered table
            String sql = "SELECT * FROM `" + foundTable + "`";
            try (Statement stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery(sql)) {

                ResultSetMetaData meta = rs.getMetaData();
                Set<String> columns = new HashSet<>();
                for (int i = 1; i <= meta.getColumnCount(); i++) {
                    columns.add(meta.getColumnName(i).toLowerCase());
                }

                // Common possible column names for the publication year
                String yearColumn = null;
                for (String candidate : Arrays.asList("year", "published_year", "publication_year", "pub_year", "year_published", "published")) {
                    if (columns.contains(candidate)) {
                        yearColumn = candidate;
                        break;
                    }
                }

                if (yearColumn == null) {
                    System.out.println("Warning: no publication-year column found. Available columns: " + columns);
                }

                while (rs.next()) {
                    int id = columns.contains("id") ? rs.getInt("id") : 0;
                    String title = columns.contains("title") ? rs.getString("title") : "(no title)";
                    String author = columns.contains("author") ? rs.getString("author") : null;
                    int year = 0;
                    if (yearColumn != null) {
                        try {
                            year = rs.getInt(yearColumn);
                            if (rs.wasNull()) year = 0;
                        } catch (SQLException e) {
                            // fallback to 0
                            year = 0;
                        }
                    }

                    Book book = new Book(id, title, author, year);
                    bookList.add(book);
                }
            }

        } catch (SQLException e) {
            System.err.println("Database error: " + e.getMessage() + " (SQLState=" + e.getSQLState() + ", ErrorCode=" + e.getErrorCode() + ")");
            return;
        }

        // Print results
        if (bookList.isEmpty()) {
            System.out.println("No books found in the database.");
        } else {
            System.out.println("Books found:");
            for (Book b : bookList) {
                System.out.println(b.getTitle() + " — " + b.getPublishedYear());
            }
        }

    }
}