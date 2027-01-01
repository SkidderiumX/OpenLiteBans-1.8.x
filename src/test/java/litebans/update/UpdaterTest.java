package litebans.update;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import litebans.lib.kotlin.jvm.internal.DefaultConstructorMarker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Covers the download machinery that stands between "Maven Central" and "code loaded into the server
 * process".
 *
 * <p>The HTTPS-only policy lives in {@link Updater#download} and is tested directly. Everything else -
 * timeouts, the size limit, checksum verification, tar extraction and traversal safety - is exercised
 * through the package visible seams with a local HTTP server, because those concerns are independent
 * of the transport's TLS layer.
 */
class UpdaterTest {
   private final Updater updater = new Updater((DefaultConstructorMarker)null);

   private HttpServer server;
   private String baseUrl;

   @BeforeEach
   void startServer() throws IOException {
      this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      this.baseUrl = "http://127.0.0.1:" + this.server.getAddress().getPort();
      this.server.start();
   }

   @AfterEach
   void stopServer() {
      if (this.server != null) {
         this.server.stop(0);
      }
   }

   private void serve(String path, byte[] body) {
      this.server.createContext(path, exchange -> {
         exchange.sendResponseHeaders(200, body.length);
         try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
         }
      });
   }

   @Test
   @DisplayName("plain HTTP downloads are refused")
   void rejectsHttp(@TempDir Path directory) {
      RuntimeException thrown = assertThrows(
         RuntimeException.class, () -> this.updater.download(directory.resolve("driver.jar").toString(), "http://example.com/driver.jar", null, null)
      );
      assertTrue(thrown.getCause() instanceof IOException, String.valueOf(thrown.getCause()));
      assertTrue(thrown.getCause().getMessage().contains("only https"), thrown.getCause().getMessage());
   }

   @Test
   @DisplayName("an existing file is never replaced, even when the download would fail")
   void keepsExistingFile(@TempDir Path directory) throws IOException {
      Path target = directory.resolve("h2.jar");
      Files.write(target, "already here".getBytes(StandardCharsets.UTF_8));

      // The URL is unusable on purpose: the method must return before it ever connects.
      this.updater.download(target.toString(), "https://127.0.0.1:1/h2.jar", null, null);

      assertEquals("already here", new String(Files.readAllBytes(target), StandardCharsets.UTF_8));
      assertTrue(noTemporaryFiles(directory), "no temporary file may be left behind");
   }

   @Test
   @DisplayName("downloads get bounded timeouts and a user agent")
   void configuresConnection() throws IOException {
      URLConnection connection = new URL("https://example.invalid/library.jar").openConnection();
      Updater.configure(connection);
      assertEquals(Updater.CONNECT_TIMEOUT_MILLIS, connection.getConnectTimeout());
      assertEquals(Updater.READ_TIMEOUT_MILLIS, connection.getReadTimeout());
      assertEquals("LiteBans/" + BuildInfo.getString2(), connection.getRequestProperty("User-Agent"));
      assertFalse(connection.getUseCaches());
   }

   @Test
   @DisplayName("a response body is written to the temporary file")
   void transfersBody(@TempDir Path directory) throws IOException {
      byte[] body = "jar-bytes".getBytes(StandardCharsets.UTF_8);
      this.serve("/ok.jar", body);

      File destination = directory.resolve("ok.jar.part").toFile();
      Updater.transfer(new URL(this.baseUrl + "/ok.jar").openConnection(), destination, Updater.MAX_DOWNLOAD_BYTES);

      assertArrayEquals(body, Files.readAllBytes(destination.toPath()));
   }

   @Test
   @DisplayName("an oversized response is aborted")
   void enforcesSizeLimit(@TempDir Path directory) throws IOException {
      this.serve("/big.jar", new byte[64 * 1024]);

      File destination = directory.resolve("big.jar.part").toFile();
      IOException thrown = assertThrows(
         IOException.class,
         () -> Updater.transfer(new URL(this.baseUrl + "/big.jar").openConnection(), destination, 1024L)
      );
      assertTrue(thrown.getMessage().contains("byte limit"), thrown.getMessage());
   }

   @Test
   @DisplayName("a stalled response times out instead of hanging startup")
   void readTimeout(@TempDir Path directory) throws IOException {
      this.server.createContext("/slow.jar", exchange -> {
         try {
            Thread.sleep(2000L);
         } catch (InterruptedException var2) {
            Thread.currentThread().interrupt();
         }

         exchange.sendResponseHeaders(200, 0);
         exchange.close();
      });

      URLConnection connection = new URL(this.baseUrl + "/slow.jar").openConnection();
      connection.setReadTimeout(150);

      File destination = directory.resolve("slow.jar.part").toFile();
      assertThrows(SocketTimeoutException.class, () -> Updater.transfer(connection, destination, Updater.MAX_DOWNLOAD_BYTES));
   }

   @Test
   @DisplayName("checksums are verified, including the case where they do not match")
   void verifiesChecksum(@TempDir Path directory) throws IOException {
      Path file = directory.resolve("lib.jar");
      Files.write(file, "content".getBytes(StandardCharsets.UTF_8));

      String actual = Updater.sha256Of(file.toFile());
      assertEquals(64, actual.length());
      Updater.verifyChecksum(file.toFile(), actual);
      Updater.verifyChecksum(file.toFile(), actual.toUpperCase());

      String wrong = actual.substring(0, 63) + (actual.endsWith("0") ? "1" : "0");
      assertThrows(ChecksumMismatchException.class, () -> Updater.verifyChecksum(file.toFile(), wrong));
      assertTrue(file.toFile().isFile(), "a mismatching file must not be deleted by the verifier");
   }

   @Test
   @DisplayName("a corrupt archive is reported, not thrown as a random runtime error")
   void rejectsInvalidArchive(@TempDir Path directory) throws IOException {
      Path archive = directory.resolve("GeoLite2.tar.gz");
      Files.write(archive, "not a tar.gz".getBytes(StandardCharsets.UTF_8));

      assertThrows(
         IOException.class,
         () -> Updater.extractTarEntry(archive.toFile(), "GeoLite2-Country.mmdb", directory.resolve("out.mmdb").toFile())
      );
   }

   @Test
   @DisplayName("a missing archive entry is reported by name")
   void reportsMissingEntry(@TempDir Path directory) throws IOException {
      Path archive = directory.resolve("download.tar.gz");
      Files.write(archive, TarGz.archive("GeoLite2-Country_20240101/README.txt", "hi".getBytes(StandardCharsets.UTF_8)));

      IOException thrown = assertThrows(
         IOException.class,
         () -> Updater.extractTarEntry(archive.toFile(), "GeoLite2-Country.mmdb", directory.resolve("out.mmdb").toFile())
      );
      assertTrue(thrown.getMessage().contains("GeoLite2-Country.mmdb"), thrown.getMessage());
   }

   @Test
   @DisplayName("the GeoIP database is extracted from the MaxMind archive layout")
   void extractsDatabase(@TempDir Path directory) throws IOException {
      byte[] database = "MMDB-PAYLOAD".getBytes(StandardCharsets.UTF_8);
      Path archive = directory.resolve("download.tar.gz");
      Files.write(
         archive,
         TarGz.archive(
            "GeoLite2-Country_20240101/GeoLite2-Country-Locations-en.csv",
            "csv".getBytes(StandardCharsets.UTF_8),
            "GeoLite2-Country_20240101/GeoLite2-Country.mmdb",
            database
         )
      );

      Path destination = directory.resolve("GeoLite2-Country.mmdb");
      Updater.extractTarEntry(archive.toFile(), "GeoLite2-Country.mmdb", destination.toFile());

      assertArrayEquals(database, Files.readAllBytes(destination));
   }

   @Test
   @DisplayName("archive entries cannot write outside the destination")
   void ignoresPathTraversal(@TempDir Path directory) throws IOException {
      Path archive = directory.resolve("evil.tar.gz");
      Files.write(
         archive,
         TarGz.archive(
            "../../escaped.mmdb",
            "evil".getBytes(StandardCharsets.UTF_8),
            "GeoLite2-Country_20240101/GeoLite2-Country.mmdb",
            "good".getBytes(StandardCharsets.UTF_8)
         )
      );

      Path destination = directory.resolve("nested").resolve("GeoLite2-Country.mmdb");
      Files.createDirectories(destination.getParent());
      Updater.extractTarEntry(archive.toFile(), "GeoLite2-Country.mmdb", destination.toFile());

      assertEquals("good", new String(Files.readAllBytes(destination), StandardCharsets.UTF_8));
      assertFalse(Files.exists(directory.resolve("escaped.mmdb")), "an entry name must never be used as a path");
      assertFalse(Files.exists(destination.getParent().resolve("escaped.mmdb")));
   }

   @Test
   @DisplayName("archive detection is based on the URL, not on the file name")
   void detectsArchives() {
      assertTrue(Updater.isTarGz("https://download.maxmind.com/app/geoip_download?edition_id=GeoLite2-Country&suffix=tar.gz"));
      assertTrue(Updater.isTarGz("https://example.com/library.TAR.GZ"));
      assertFalse(Updater.isTarGz("https://repo1.maven.org/maven2/com/h2database/h2/1.4.200/h2-1.4.200.jar"));
   }

   private static boolean noTemporaryFiles(Path directory) throws IOException {
      String[] names = directory.toFile().list();
      if (names == null) {
         return true;
      }

      return Arrays.stream(names).noneMatch(name -> name.endsWith(".part"));
   }
}
