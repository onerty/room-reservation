import java.sql.DriverManager;
import java.sql.SQLException;

class JdbcServerIdentity {
    public static void main(String[] args) throws SQLException {
        try (var connection = DriverManager.getConnection(System.getenv("VERIFY_JDBC_URL"),
                     System.getenv("VERIFY_JDBC_USERNAME"), System.getenv("VERIFY_JDBC_PASSWORD"));
             var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT @@server_uuid")) {
            if (!rows.next() || rows.getString(1) == null || rows.getString(1).isBlank()) {
                throw new SQLException("MySQL did not report a server UUID");
            }
            System.out.println(rows.getString(1));
        }
    }
}
