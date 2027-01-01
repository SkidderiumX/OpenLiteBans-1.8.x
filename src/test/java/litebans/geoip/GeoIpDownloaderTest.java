package litebans.geoip;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link GeoIpDownloader#fileNameOf(String, String)} decides which file a configured GeoIP URL is
 * stored as, and the plugin hands the resulting names back to {@link GeoIp} to decide which jars are
 * still needed. Getting it wrong means a jar downloads again on every start or, worse, is written to
 * an unexpected name in the library folder.
 */
class GeoIpDownloaderTest {
   @Test
   @DisplayName("the file name is taken from the URL path, ignoring the query string")
   void takesNameFromPath() {
      assertEquals(
         "geoip2-2.17.0.jar",
         GeoIpDownloader.fileNameOf("https://repo1.maven.org/maven2/com/maxmind/geoip2/geoip2/2.17.0/geoip2-2.17.0.jar", "fallback.jar")
      );
      assertEquals(
         "jackson-core-2.18.2.jar",
         GeoIpDownloader.fileNameOf("https://repo1.maven.org/maven2/com/fasterxml/jackson/core/jackson-core/2.18.2/jackson-core-2.18.2.jar?x=1", "fallback.jar")
      );
   }

   @Test
   @DisplayName("URLs without a file name fall back to a generated one")
   void fallsBack() {
      assertEquals("fallback.jar", GeoIpDownloader.fileNameOf("https://example.com/", "fallback.jar"));
      assertEquals("fallback.jar", GeoIpDownloader.fileNameOf("https://example.com", "fallback.jar"));
   }

   @Test
   @DisplayName("the GeoIP database file name matches what the archive contains")
   void databaseName() {
      assertEquals("GeoLite2-Country.mmdb", GeoIpDownloader.DATABASE_NAME);
   }
}
