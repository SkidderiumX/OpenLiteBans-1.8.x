package litebans.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code config.yml} is never rewritten on upgrade, so the only lever over an existing installation is
 * a warning. These tests pin down that the warning fires for the versions this release replaced and
 * stays quiet for the ones it ships.
 */
class LibraryPinsTest {
   @Test
   @DisplayName("outdated driver pins are reported once each")
   void reportsOutdatedDrivers() {
      List<String> warnings = LibraryPins.checkDrivers(
         new String[]{
            "https://repo1.maven.org/maven2/com/h2database/h2/1.4.197/h2-1.4.197.jar:aa",
            "https://repo1.maven.org/maven2/org/postgresql/postgresql/42.4.0/postgresql-42.4.0.jar:bb",
            "https://repo1.maven.org/maven2/org/xerial/sqlite-jdbc/3.8.11.1/sqlite-jdbc-3.8.11.1.jar:cc",
            "https://example.com/unrelated.jar:dd"
         }
      );

      assertEquals(3, warnings.size(), warnings.toString());
      assertTrue(warnings.get(0).contains("h2/1.4.197"), warnings.get(0));
      assertTrue(warnings.get(0).contains("sql.drivers"), warnings.get(0));
      assertTrue(warnings.get(1).contains("CVE-2024-1597"), warnings.get(1));
      assertTrue(warnings.get(2).contains("sqlite-jdbc/3.8.11.1"), warnings.get(2));
   }

   @Test
   @DisplayName("a MariaDB driver that cannot be loaded by Java 8 is reported")
   void reportsJava11MariadbDriver() {
      List<String> warnings = LibraryPins.checkDrivers(
         new String[]{"https://repo1.maven.org/maven2/org/mariadb/jdbc/mariadb-java-client/3.5.11/mariadb-java-client-3.5.11.jar:aa"}
      );

      assertEquals(1, warnings.size(), warnings.toString());
      assertTrue(warnings.get(0).contains("Java 11"), warnings.get(0));
      assertTrue(warnings.get(0).contains("2.7.12"), warnings.get(0));
   }

   @Test
   @DisplayName("the driver pins this version ships are not reported")
   void quietForCurrentDrivers() {
      List<String> warnings = LibraryPins.checkDrivers(
         new String[]{
            "https://repo1.maven.org/maven2/com/h2database/h2/1.4.200/h2-1.4.200.jar:aa",
            "https://repo1.maven.org/maven2/org/postgresql/postgresql/42.7.15/postgresql-42.7.15.jar:bb",
            "https://repo1.maven.org/maven2/org/mariadb/jdbc/mariadb-java-client/2.7.12/mariadb-java-client-2.7.12.jar:cc",
            "https://repo1.maven.org/maven2/org/xerial/sqlite-jdbc/3.46.1.3/sqlite-jdbc-3.46.1.3.jar:ee",
            "https://repo1.maven.org/maven2/mysql/mysql-connector-java/8.0.33/mysql-connector-java-8.0.33.jar:dd"
         }
      );

      assertTrue(warnings.isEmpty(), warnings.toString());
   }

   @Test
   @DisplayName("outdated GeoIP pins are reported")
   void reportsOutdatedGeoIp() {
      List<String> warnings = LibraryPins.checkGeoIp(
         new String[]{
            "https://repo1.maven.org/maven2/com/maxmind/geoip2/geoip2/2.1.0/geoip2-2.1.0.jar:aa",
            "https://repo1.maven.org/maven2/com/fasterxml/jackson/core/jackson-databind/2.4.3/jackson-databind-2.4.3.jar:bb"
         }
      );

      assertEquals(2, warnings.size(), warnings.toString());
      assertTrue(warnings.get(0).contains("geoip.download.api"), warnings.get(0));
      assertTrue(warnings.get(1).contains("jackson-databind/2.4.3"), warnings.get(1));
   }

   @Test
   @DisplayName("a missing or empty configuration produces no warnings")
   void toleratesEmptyConfiguration() {
      assertTrue(LibraryPins.checkDrivers(null).isEmpty());
      assertTrue(LibraryPins.checkGeoIp(new String[0]).isEmpty());
      assertTrue(LibraryPins.checkDrivers(new String[]{null, ""}).isEmpty());
   }

   @Test
   @DisplayName("publishing never overwrites an existing file")
   void publishRefusesToOverwrite(@TempDir Path directory) throws IOException {
      Path source = directory.resolve("library.jar.part");
      Path target = directory.resolve("library.jar");
      Files.write(source, "new".getBytes(StandardCharsets.UTF_8));
      Files.write(target, "old".getBytes(StandardCharsets.UTF_8));

      IOException thrown = assertThrows(IOException.class, () -> Updater.publish(source.toFile(), target.toFile()));
      assertTrue(thrown.getMessage().contains("Refusing to overwrite"), thrown.getMessage());
      assertEquals("old", new String(Files.readAllBytes(target), StandardCharsets.UTF_8));
      assertTrue(Files.exists(source), "the temporary file is removed by the caller, not here");
   }

   @Test
   @DisplayName("publishing moves the temporary file into place")
   void publishMoves(@TempDir Path directory) throws IOException {
      Path source = directory.resolve("library.jar.part");
      Path target = directory.resolve("library.jar");
      Files.write(source, "new".getBytes(StandardCharsets.UTF_8));

      Updater.publish(source.toFile(), target.toFile());

      assertEquals("new", new String(Files.readAllBytes(target), StandardCharsets.UTF_8));
      assertFalse(Files.exists(source));
   }
}
