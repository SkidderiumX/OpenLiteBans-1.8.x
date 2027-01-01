package litebans.update;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Detects configuration that still pins a runtime library version this release no longer ships.
 *
 * <p>{@code config.yml} is never rewritten on upgrade, so an existing installation keeps downloading
 * whatever it was configured with - including library versions with known vulnerabilities, and
 * including jars of a library that a newer plugin version no longer needs. Nothing is deleted or
 * rewritten here: the administrator gets a warning that names the outdated entry and its replacement,
 * because silently changing a configured URL or checksum would both hide the change and break the
 * integrity guarantee.
 *
 * <p>The replacement entries are the ones shipped in {@code src/main/resources/config.yml} of this
 * version; see {@code SECURITY.md} for why each pin exists.
 */
public final class LibraryPins {
   /** Coordinates that are known to be outdated, with the reason they must be replaced. */
   private static final String[][] OUTDATED = {
      {"geoip2/2.1.0", "geoip2 2.1.0 (and the jackson-databind 2.4.3 it needs) has known deserialization vulnerabilities"},
      {"jackson-databind/2.4.3", "jackson-databind 2.4.3 has known deserialization vulnerabilities"},
      {"jackson-core/2.4.3", "jackson-core 2.4.3 belongs to the outdated jackson-databind 2.4.3 stack"},
      {"jackson-annotations/2.4.3", "jackson-annotations 2.4.3 belongs to the outdated jackson-databind 2.4.3 stack"},
      {"maxmind-db/1.0.0", "maxmind-db 1.0.0 is the reader used by geoip2 2.1.0"},
      {"h2/1.4.197", "H2 1.4.197 has known JNDI remote-code-execution issues; 1.4.200 fixes part of them without changing the database format"},
      {"postgresql/42.4.0", "PostgreSQL JDBC 42.4.0 is affected by CVE-2024-1597"},
      {"sqlite-jdbc/3.8.11.1", "sqlite-jdbc 3.8.11.1 bundles a 2015 SQLite build"},
      {"mariadb-java-client/3.", "MariaDB Connector/J 3.x is compiled for Java 11 and cannot be loaded by a Java 8 server; 2.7.12 is the newest release that supports Java 8"}
   };

   private LibraryPins() {
   }

   /** @return warnings for {@code sql.drivers} entries that pin an outdated driver. */
   @NotNull
   public static List<String> checkDrivers(@Nullable String[] entries) {
      return check(entries, "sql.drivers", "the driver list in src/main/resources/config.yml");
   }

   /** @return warnings for {@code geoip.download.api} entries that pin an outdated library. */
   @NotNull
   public static List<String> checkGeoIp(@Nullable String[] entries) {
      return check(entries, "geoip.download.api", "the geoip.download.api list in src/main/resources/config.yml");
   }

   @NotNull
   private static List<String> check(@Nullable String[] entries, String key, String replacementSource) {
      List<String> warnings = new ArrayList<String>();
      if (entries == null) {
         return warnings;
      }

      for (String entry : entries) {
         if (entry == null) {
            continue;
         }

         for (String[] outdated : OUTDATED) {
            if (entry.contains(outdated[0])) {
               warnings.add(
                  key
                     + " still uses "
                     + outdated[0]
                     + ": "
                     + outdated[1]
                     + ". Replace the entry(s) with the ones in "
                     + replacementSource
                     + " of this version, and delete the old jars from plugins/LiteBans/lib so they are no longer loaded."
               );
               break;
            }
         }
      }

      return warnings;
   }
}
