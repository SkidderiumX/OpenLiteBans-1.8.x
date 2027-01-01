package litebans.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import litebans.database.SqlConnectionUrl.TlsMode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test for the default database: the URL the plugin builds for H2 is handed to the real
 * H2 driver, a database is created, closed and reopened, and the resulting files are inspected.
 *
 * <p>This is the test the JDBC URL regression needed. With {@code sql.options} glued onto the H2 URL,
 * the driver happily created a database called
 * {@code litebansuseSSL=false&serverTimezone=UTC.mv.db} instead of opening {@code litebans.mv.db}, so
 * every restart looked like a fresh installation and the whole history appeared to be gone.
 */
class H2DatabaseTest {

   /** Every value an existing {@code config.yml} can contain: the new default and what older releases shipped. */
   private static final String[] OPTIONS = {"", "useSSL=false&serverTimezone=UTC", "useSSL=true&serverTimezone=UTC"};

   @BeforeAll
   static void loadDriver() throws ClassNotFoundException {
      // Loaded the same way the plugin loads it at runtime (through its own driver class loader).
      Class.forName("org.h2.Driver");
   }

   @Test
   @DisplayName("the H2 database is created under the plugin folder, with the expected file name")
   void createsDatabaseInPluginFolder(@TempDir Path dataFolder) throws Exception {
      String databasePath = new File(dataFolder.toFile(), "litebans").getAbsolutePath();

      for (String options : OPTIONS) {
         SqlConnectionUrl.Built built = SqlConnectionUrl.build("h2", databasePath, "litebans", options, TlsMode.REQUIRED);
         assertFalse(built.getUrl().contains("useSSL"), built.getUrl());
         assertFalse(built.getUrl().contains("serverTimezone"), built.getUrl());

         try (Connection connection = DriverManager.getConnection(built.getUrl(), "", "")) {
            assertTrue(connection.isValid(5));
         }
      }

      File expected = new File(dataFolder.toFile(), "litebans.mv.db");
      assertTrue(expected.isFile(), "expected " + expected + " but found " + list(dataFolder));

      String[] files = dataFolder.toFile().list();
      assertNotNull(files);
      for (String name : files) {
         assertFalse(name.contains("useSSL"), "a database file was created from connection options: " + name);
         assertFalse(name.contains("serverTimezone"), "a database file was created from connection options: " + name);
      }
   }

   @Test
   @DisplayName("data written before a restart is still there afterwards")
   void dataSurvivesReconnect(@TempDir Path dataFolder) throws Exception {
      String databasePath = new File(dataFolder.toFile(), "litebans").getAbsolutePath();
      String url = SqlConnectionUrl.build("h2", databasePath, "litebans", "useSSL=false&serverTimezone=UTC", TlsMode.PREFERRED).getUrl();

      try (Connection connection = DriverManager.getConnection(url, "", "")) {
         try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE litebans_history (id INT PRIMARY KEY, name VARCHAR(32))");
            statement.execute("INSERT INTO litebans_history (id, name) VALUES (1, 'banned-player')");
         }
      }

      // Simulate a plugin restart with the new default configuration: same address, different options.
      String reopened = SqlConnectionUrl.build("h2", databasePath, "litebans", "", TlsMode.REQUIRED).getUrl();
      try (Connection connection = DriverManager.getConnection(reopened, "", "")) {
         try (Statement statement = connection.createStatement();
              ResultSet rows = statement.executeQuery("SELECT name FROM litebans_history WHERE id = 1")) {
            assertTrue(rows.next(), "the punishment history disappeared after reconnecting with different options");
            assertEquals("banned-player", rows.getString(1));
         }
      }
   }

   @Test
   @DisplayName("H2 settings written in config.yml are accepted by the driver")
   void acceptsNativeH2Settings(@TempDir Path dataFolder) throws Exception {
      String databasePath = new File(dataFolder.toFile(), "litebans").getAbsolutePath();
      String url = SqlConnectionUrl.build("h2", databasePath, "litebans", ";DB_CLOSE_DELAY=-1", TlsMode.PREFERRED).getUrl();

      try (Connection connection = DriverManager.getConnection(url, "", "");
           Statement statement = connection.createStatement();
           ResultSet rows = statement.executeQuery("SELECT 1")) {
         assertTrue(rows.next());
         assertEquals(1, rows.getInt(1));
      }
   }

   private static String list(Path directory) {
      StringBuilder builder = new StringBuilder();
      String[] names = directory.toFile().list();
      if (names != null) {
         for (String name : names) {
            if (builder.length() > 0) {
               builder.append(", ");
            }

            builder.append(name);
         }
      }

      return builder.toString();
   }
}
