package setup;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.junit.jupiter.api.Test;

/** Run with {@code ./mvnw test} after {@code docker compose up -d --wait}. */
class SetupCheckTest {

    @Test
    void theJdkIs17OrNewer() {
        int feature = Runtime.version().feature();
        System.out.println("[setup] Java " + Runtime.version());
        assertTrue(feature >= 17, "JDK 17 or newer is needed, this is " + feature);
    }

    @Test
    void mysqlInDockerAnswers() throws Exception {
        String port = System.getenv().getOrDefault("MYSQL_PORT", "3306");
        String url = "jdbc:mysql://127.0.0.1:" + port + "/catalog";
        try (Connection connection = DriverManager.getConnection(url, "root", "shopcentral");
                Statement statement = connection.createStatement();
                ResultSet row = statement.executeQuery("select version()")) {
            assertTrue(row.next());
            System.out.println("[setup] MySQL " + row.getString(1) + " on port " + port);
            assertTrue(row.getString(1).startsWith("8.4"), "MySQL 8.4 is expected");
        }
    }
}
