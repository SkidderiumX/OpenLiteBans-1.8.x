package litebans.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import litebans.database.SqlConnectionUrl.TlsMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The JDBC URL is the difference between "the plugin opens your database" and "the plugin silently
 * creates an empty database next to it", so every supported driver is checked here.
 *
 * <p>Regression context: {@code sql.options} used to be appended to every URL with a hardcoded
 * exception for the two exact strings older releases shipped. With the shipped MySQL options
 * ({@code useSSL=...&serverTimezone=UTC}) and the default H2 driver that produced
 * {@code jdbc:h2:///…/litebansuseSSL=...&serverTimezone=UTC}, i.e. a database file with a different
 * name - a fresh, empty database on every fresh installation and for every administrator whose
 * {@code sql.options} differed from those two strings.
 */
class SqlConnectionUrlTest {
   private static final String H2_PATH = "/srv/minecraft/plugins/LiteBans/litebans";
   private static final String SQLITE_PATH = "/srv/minecraft/plugins/LiteBans/litebans.sqlite";

   @Test
   @DisplayName("H2 (the default driver) builds a file URL and never receives connection properties")
   void h2Default() {
      SqlConnectionUrl.Built built = SqlConnectionUrl.build("h2", H2_PATH, "litebans", "", TlsMode.REQUIRED);
      assertEquals("jdbc:h2://" + H2_PATH + ";TRACE_LEVEL_FILE=0;TRACE_LEVEL_SYSTEM_OUT=0", built.getUrl());
      assertTrue(built.getWarnings().isEmpty(), built.getWarnings().toString());
   }

   @Test
   @DisplayName("H2 ignores the MySQL options older configurations still contain")
   void h2WithLegacyMySqlOptions() {
      SqlConnectionUrl.Built built = SqlConnectionUrl.build("h2", H2_PATH, "litebans", "useSSL=false&serverTimezone=UTC", TlsMode.REQUIRED);
      assertEquals("jdbc:h2://" + H2_PATH + ";TRACE_LEVEL_FILE=0;TRACE_LEVEL_SYSTEM_OUT=0", built.getUrl());
      assertFalse(built.getUrl().contains("useSSL"), "the options must not become part of the database path");
      assertFalse(built.getUrl().contains("serverTimezone"), "the options must not become part of the database path");
      assertFalse(built.getUrl().contains("&"), "no MySQL style property list may be appended to an H2 URL");
      assertEquals(1, built.getWarnings().size());
      assertTrue(built.getWarnings().get(0).contains("sql.options"), built.getWarnings().get(0));
   }

   @Test
   @DisplayName("H2 keeps settings that are written in H2 syntax")
   void h2WithNativeSettings() {
      SqlConnectionUrl.Built built = SqlConnectionUrl.build("h2", H2_PATH, "litebans", ";MODE=MySQL;DB_CLOSE_DELAY=-1", TlsMode.PREFERRED);
      assertEquals("jdbc:h2://" + H2_PATH + ";MODE=MySQL;DB_CLOSE_DELAY=-1;TRACE_LEVEL_FILE=0;TRACE_LEVEL_SYSTEM_OUT=0", built.getUrl());
      assertTrue(built.getWarnings().isEmpty(), built.getWarnings().toString());
   }

   @Test
   @DisplayName("H2 accepts settings without the leading semicolon")
   void h2WithSettingsWithoutSemicolon() {
      SqlConnectionUrl.Built built = SqlConnectionUrl.build("h2", H2_PATH, "litebans", "MODE=MySQL", TlsMode.PREFERRED);
      assertTrue(built.getUrl().contains(";MODE=MySQL;"), built.getUrl());
   }

   @Test
   @DisplayName("SQLite builds a file URL and takes no properties")
   void sqlite() {
      SqlConnectionUrl.Built built = SqlConnectionUrl.build("sqlite", SQLITE_PATH, "litebans", "useSSL=false", TlsMode.REQUIRED);
      assertEquals("jdbc:sqlite:" + SQLITE_PATH, built.getUrl());
      assertFalse(built.getWarnings().isEmpty());
   }

   @Test
   @DisplayName("MySQL uses sslMode and keeps custom options")
   void mysqlTls() {
      assertEquals(
         "jdbc:mysql://db.example.net:3306/litebans?sslMode=REQUIRED",
         SqlConnectionUrl.build("mysql", "db.example.net:3306", "litebans", "", TlsMode.REQUIRED).getUrl()
      );
      assertEquals(
         "jdbc:mysql://db.example.net:3306/litebans?serverTimezone=UTC&sslMode=REQUIRED",
         SqlConnectionUrl.build("mysql", "db.example.net:3306", "litebans", "serverTimezone=UTC", TlsMode.REQUIRED).getUrl()
      );
      assertEquals(
         "jdbc:mysql://db.example.net/litebans?serverTimezone=UTC&sslMode=VERIFY_IDENTITY",
         SqlConnectionUrl.build("mysql", "db.example.net", "litebans", "?serverTimezone=UTC", TlsMode.VERIFY_FULL).getUrl()
      );
      assertEquals(
         "jdbc:mysql://db.example.net:3306/litebans?sslMode=DISABLED",
         SqlConnectionUrl.build("mysql", "db.example.net:3306", "litebans", "", TlsMode.DISABLED).getUrl()
      );
   }

   @Test
   @DisplayName("MySQL 'preferred' relies on the driver default and adds nothing")
   void mysqlPreferred() {
      assertEquals(
         "jdbc:mysql://db.example.net:3306/litebans",
         SqlConnectionUrl.build("mysql", "db.example.net:3306", "litebans", "", TlsMode.PREFERRED).getUrl()
      );
   }

   @Test
   @DisplayName("an explicit TLS property in sql.options is never overwritten")
   void explicitOptionsWin() {
      SqlConnectionUrl.Built built = SqlConnectionUrl.build("mysql", "db.example.net:3306", "litebans", "useSSL=false", TlsMode.REQUIRED);
      assertEquals("jdbc:mysql://db.example.net:3306/litebans?useSSL=false", built.getUrl());
      assertEquals(1, built.getWarnings().size());
      assertTrue(built.getWarnings().get(0).contains("sql.tls"), built.getWarnings().get(0));
      assertNotNull(SqlConnectionUrl.unencryptedWarning("mysql", built.getUrl(), TlsMode.REQUIRED));
   }

   @Test
   @DisplayName("MariaDB maps onto its own sslMode values")
   void mariadbTls() {
      assertEquals(
         "jdbc:mariadb://db.example.net:3306/litebans?sslMode=TRUST",
         SqlConnectionUrl.build("mariadb", "db.example.net:3306", "litebans", "", TlsMode.REQUIRED).getUrl()
      );
      assertEquals(
         "jdbc:mariadb://db.example.net:3306/litebans?sslMode=VERIFY_FULL",
         SqlConnectionUrl.build("mariadb", "db.example.net:3306", "litebans", "", TlsMode.VERIFY_FULL).getUrl()
      );
      assertEquals(
         "jdbc:mariadb://db.example.net:3306/litebans?sslMode=DISABLE",
         SqlConnectionUrl.build("mariadb", "db.example.net:3306", "litebans", "", TlsMode.DISABLED).getUrl()
      );
   }

   @Test
   @DisplayName("PostgreSQL uses sslmode, not the MySQL useSSL property")
   void postgresTls() {
      assertEquals(
         "jdbc:postgresql://db.example.net:5432/litebans?sslmode=require",
         SqlConnectionUrl.build("pgsql", "db.example.net:5432", "litebans", "", TlsMode.REQUIRED).getUrl()
      );
      assertEquals(
         "jdbc:postgresql://db.example.net:5432/litebans?sslmode=verify-ca",
         SqlConnectionUrl.build("postgresql", "db.example.net:5432", "litebans", "", TlsMode.VERIFY_CA).getUrl()
      );
      assertEquals(
         // sql.options keeps its own order and comes first; sslmode is appended after it.
         "jdbc:postgresql://db.example.net:5432/litebans?ApplicationName=litebans&sslmode=verify-full",
         SqlConnectionUrl.build("postgres", "db.example.net:5432", "litebans", "ApplicationName=litebans", TlsMode.VERIFY_FULL).getUrl()
      );
      assertEquals(
         "jdbc:postgresql://db.example.net:5432/litebans?sslmode=disable",
         SqlConnectionUrl.build("postgresql", "db.example.net:5432", "litebans", "", TlsMode.DISABLED).getUrl()
      );
   }

   @Test
   @DisplayName("PostgreSQL 'preferred' leaves the pgjdbc default (prefer) alone")
   void postgresPreferred() {
      assertEquals(
         "jdbc:postgresql://db.example.net:5432/litebans",
         SqlConnectionUrl.build("postgresql", "db.example.net:5432", "litebans", "", TlsMode.PREFERRED).getUrl()
      );
   }

   @Test
   @DisplayName("PostgreSQL recognises its own plaintext switch")
   void postgresPlaintextWarning() {
      assertNotNull(SqlConnectionUrl.unencryptedWarning("pgsql", "jdbc:postgresql://db/litebans?sslmode=disable", TlsMode.REQUIRED));
      assertNull(SqlConnectionUrl.unencryptedWarning("pgsql", "jdbc:postgresql://db/litebans?sslmode=require", TlsMode.REQUIRED));
      assertNull(SqlConnectionUrl.unencryptedWarning("h2", "jdbc:h2:///tmp/litebans", TlsMode.REQUIRED));
   }

   @Test
   @DisplayName("driver names are normalised and validated")
   void driverNames() {
      assertEquals("postgresql", SqlConnectionUrl.normalizeDriver("PgSQL"));
      assertEquals("postgresql", SqlConnectionUrl.normalizeDriver("postgres"));
      assertEquals("h2", SqlConnectionUrl.normalizeDriver(" H2 "));
      assertTrue(SqlConnectionUrl.isEmbedded("H2"));
      assertTrue(SqlConnectionUrl.isEmbedded("sqlite"));
      assertFalse(SqlConnectionUrl.isEmbedded("mysql"));
      assertTrue(SqlConnectionUrl.isMySqlFamily("mariadb"));
      assertFalse(SqlConnectionUrl.isMySqlFamily("postgresql"));
      assertTrue(SqlConnectionUrl.isSupported("pgsql"));
      assertFalse(SqlConnectionUrl.isSupported("oracle"));
      assertThrows(IllegalArgumentException.class, () -> SqlConnectionUrl.build("oracle", "localhost:1521", "litebans", "", TlsMode.PREFERRED));
      assertThrows(IllegalArgumentException.class, () -> SqlConnectionUrl.build("mysql", "", "litebans", "", TlsMode.PREFERRED));
      assertThrows(IllegalArgumentException.class, () -> SqlConnectionUrl.build("mysql", null, "litebans", "", TlsMode.PREFERRED));
   }

   @Test
   @DisplayName("sql.tls values are parsed leniently and unknown values fall back")
   void tlsModeParsing() {
      assertEquals(TlsMode.DISABLED, TlsMode.parse("disabled"));
      assertEquals(TlsMode.DISABLED, TlsMode.parse("off"));
      assertEquals(TlsMode.REQUIRED, TlsMode.parse(" Required "));
      assertEquals(TlsMode.REQUIRED, TlsMode.parse("require"));
      assertEquals(TlsMode.VERIFY_CA, TlsMode.parse("verify-ca"));
      assertEquals(TlsMode.VERIFY_FULL, TlsMode.parse("verify_full"));
      assertEquals(TlsMode.VERIFY_FULL, TlsMode.parse("verify-identity"));
      assertNull(TlsMode.parse("nonsense"));
      assertNull(TlsMode.parse(""));
      assertNull(TlsMode.parse(null));
      assertEquals(TlsMode.PREFERRED, TlsMode.fromString("nonsense", TlsMode.PREFERRED));
      assertEquals("verify_ca", TlsMode.VERIFY_CA.configName());
   }

   @Test
   @DisplayName("the default configuration (empty options) is valid for every driver")
   void defaultsAreValidForEveryDriver() {
      String[] drivers = {"h2", "sqlite", "mysql", "mariadb", "pgsql", "postgresql"};
      for (String driver : drivers) {
         SqlConnectionUrl.Built built = SqlConnectionUrl.build(driver, driver.equals("h2") || driver.equals("sqlite") ? H2_PATH : "localhost:3306", "litebans", "", TlsMode.REQUIRED);
         assertFalse(built.getUrl().isEmpty(), driver);
      }
   }
}
