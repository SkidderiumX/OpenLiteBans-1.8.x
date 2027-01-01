package litebans.update;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.GZIPInputStream;
import litebans.lib.compress.archivers.ArchiveEntry;
import litebans.lib.compress.archivers.tar.TarArchiveInputStream;
import litebans.lib.kotlin.jvm.internal.DefaultConstructorMarker;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Downloads the runtime libraries and data files that are not bundled in the plugin jar (JDBC
 * drivers, the GeoIP API jars and database, SnakeYAML).
 *
 * <p>Guarantees, in the order they matter for a plugin that loads what it downloads as code:
 *
 * <ul>
 *   <li>only {@code https} URLs are accepted, and the connection uses the JVM's default TLS
 *       verification - there is no way to disable host name or certificate checking;
 *   <li>bounded connect/read timeouts and a hard size limit, so a slow or hostile endpoint cannot
 *       hang startup or exhaust memory;
 *   <li>everything is written to a unique temporary file that is deleted on success and on failure;
 *   <li>the SHA-256 checksum (when configured) is verified <em>before</em> the file is moved into
 *       place, so a corrupted or tampered download never becomes the file the plugin loads;
 *   <li>an existing destination file is never touched. Callers treat "file exists" as "already
 *       downloaded", and replacing it could destroy a working library during a failed upgrade;
 *   <li>{@code .tar.gz} downloads (the GeoLite2 database) have the single named entry extracted
 *       into the destination; the archive itself is never written there, and entry names are never
 *       used as paths, so an archive cannot write outside the destination.
 * </ul>
 */
public final class Updater {
   /** Connect timeout for library downloads. Startup is blocked on this, so keep it short. */
   static final int CONNECT_TIMEOUT_MILLIS = 15000;
   /** Read timeout for library downloads. */
   static final int READ_TIMEOUT_MILLIS = 30000;
   /** Hard cap on a single downloaded file. The largest real target is the GeoIP country DB (~10 MB). */
   static final long MAX_DOWNLOAD_BYTES = 64L * 1024L * 1024L;

   private Updater() {
   }

   public Updater(DefaultConstructorMarker var1) {
      this();
   }

   /**
    * Downloads {@code url} to {@code targetPath}.
    *
    * @param targetPath the file to create; an existing file is left alone
    * @param url        an {@code https} URL
    * @param entryName  for {@code .tar.gz} downloads, the archive entry to extract (basename match)
    * @param sha256     the expected SHA-256 of the transfer, or {@code null} to skip verification
    * @throws RuntimeException wrapping an {@link IOException} when the download fails or the
    *                          checksum does not match
    */
   public final void download(@NotNull String targetPath, @NotNull String url, @Nullable String entryName, @Nullable String sha256) {
      try {
         File target = new File(targetPath);
         if (target.exists()) {
            return;
         }

         URL source = new URL(url);
         if (!isHttpsUrl(source)) {
            throw new IOException("Refusing to download " + url + " over " + source.getProtocol() + "; only https downloads are permitted.");
         }

         File directory = target.getAbsoluteFile().getParentFile();
         if (directory != null && !directory.exists() && !directory.mkdirs() && !directory.exists()) {
            throw new IOException("Could not create directory " + directory.getAbsolutePath());
         }

         URLConnection connection = source.openConnection();
         configure(connection);

         File downloaded = createTempFile(directory, target.getName());
         File extracted = isTarGz(url) ? createTempFile(directory, target.getName()) : downloaded;

         try {
            transfer(connection, downloaded, MAX_DOWNLOAD_BYTES);
            if (sha256 != null) {
               verifyChecksum(downloaded, sha256);
            }

            if (isTarGz(url)) {
               extractTarEntry(downloaded, entryName == null ? target.getName() : entryName, extracted);
            }

            publish(extracted, target);
         } finally {
            // Both temporaries are always removed: after success they have been moved (or copied) into
            // place, after failure they must not be mistaken for a completed download.
            delete(downloaded);
            if (extracted != downloaded) {
               delete(extracted);
            }
         }
      } catch (IOException var6) {
         throw new RuntimeException(var6);
      }
   }

   /**
    * Legacy entry point without a checksum, kept for the call sites that pass the checksum to the
    * loader instead. New code should use {@link #download}.
    */
   public final void handleString(@NotNull String var1, @NotNull String var2, @NotNull String var3, @NotNull Object[] var4) {
      this.download(var1, var2, var3, null);
   }

   public static void handleStringDefault(Updater var0, String var1, String var2, String var3, Object[] var4, int var5, Object var6) {
      if ((var5 & 4) != 0) {
         var3 = var1;
      }

      var0.download(var1, var2, var3, null);
   }

   /** SHA-256 of a byte array, as a lower-case hex string. */
   public final String getString(@NotNull byte[] var1) {
      try {
         MessageDigest var2 = MessageDigest.getInstance("SHA-256");
         var2.reset();
         byte[] var3 = var2.digest(var1);
         var2.reset();
         return this.getString2(var3);
      } catch (Exception var4) {
         throw new RuntimeException(var4);
      }
   }

   public final String getString2(@Nullable byte[] var1) {
      BigInteger var2 = new BigInteger(1, var1);
      StringBuilder var3 = new StringBuilder(var2.toString(16));

      while (var3.length() < 64) {
         var3.insert(0, '0');
      }

      return var3.toString();
   }

   /** @return true when {@code url} uses the https scheme. */
   static boolean isHttpsUrl(@NotNull URL url) {
      return "https".equalsIgnoreCase(url.getProtocol());
   }

   static boolean isTarGz(@NotNull String url) {
      return url.toLowerCase(Locale.ENGLISH).contains("tar.gz");
   }

   /** Applies the download policy to the connection. Package visible so that tests can assert it. */
   static void configure(@NotNull URLConnection connection) {
      connection.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
      connection.setReadTimeout(READ_TIMEOUT_MILLIS);
      connection.setRequestProperty("User-Agent", "LiteBans/" + BuildInfo.getString2());
      connection.setUseCaches(false);
   }

   /** Streams the response body to {@code destination}, aborting past {@code maxBytes}. */
   static void transfer(@NotNull URLConnection connection, @NotNull File destination, long maxBytes) throws IOException {
      InputStream input = connection.getInputStream();
      OutputStream output = null;

      try {
         output = new BufferedOutputStream(new FileOutputStream(destination), 8192);
         copyWithLimit(input, output, maxBytes);
      } finally {
         closeQuietly(output);
         closeQuietly(input);
      }
   }

   /** Copies {@code input} to {@code output}, aborting when more than {@code maxBytes} arrive. */
   static void copyWithLimit(@NotNull InputStream input, @NotNull OutputStream output, long maxBytes) throws IOException {
      byte[] buffer = new byte[8192];
      long total = 0L;
      int read;

      while ((read = input.read(buffer)) != -1) {
         total += (long)read;
         if (total > maxBytes) {
            throw new IOException("Download aborted: response exceeded the " + maxBytes + " byte limit.");
         }

         output.write(buffer, 0, read);
      }
   }

   /** Verifies {@code file} against a lower-case hex SHA-256, throwing when it does not match. */
   static void verifyChecksum(@NotNull File file, @NotNull String expected) throws IOException {
      String actual = sha256Of(file);
      if (!actual.equalsIgnoreCase(expected.trim())) {
         throw new ChecksumMismatchException(file, expected.trim(), actual);
      }
   }

   @NotNull
   static String sha256Of(@NotNull File file) throws IOException {
      MessageDigest digest;
      try {
         digest = MessageDigest.getInstance("SHA-256");
      } catch (Exception var10) {
         throw new IOException("SHA-256 is not available", var10);
      }

      InputStream input = new BufferedInputStream(new FileInputStream(file), 8192);

      try {
         byte[] buffer = new byte[8192];
         int read;
         while ((read = input.read(buffer)) != -1) {
            digest.update(buffer, 0, read);
         }
      } finally {
         closeQuietly(input);
      }

      byte[] hash = digest.digest();
      StringBuilder builder = new StringBuilder(64);
      for (byte value : hash) {
         builder.append(Character.forDigit(value >> 4 & 15, 16));
         builder.append(Character.forDigit(value & 15, 16));
      }

      return builder.toString();
   }

   /**
    * Extracts a single named entry from a gzipped tar archive.
    *
    * <p>Only the entry's <em>content</em> is used: the name is compared as a basename and the data is
    * always written to {@code destination}, so an archive containing {@code ../} entries cannot write
    * anywhere but the destination file.
    */
   static void extractTarEntry(@NotNull File archiveFile, @NotNull String entryName, @NotNull File destination) throws IOException {
      TarArchiveInputStream archive = new TarArchiveInputStream(
         new GZIPInputStream(new BufferedInputStream(new FileInputStream(archiveFile), 8192)), "UTF-8"
      );

      try {
         ArchiveEntry entry;
         while ((entry = archive.getArchiveEntry()) != null) {
            if (entry.isDirectory()) {
               continue;
            }

            String name = entry.getName();
            if (name == null || !(name.equals(entryName) || name.endsWith('/' + entryName))) {
               continue;
            }

            OutputStream output = new BufferedOutputStream(new FileOutputStream(destination), 8192);

            try {
               copyWithLimit(archive, output, MAX_DOWNLOAD_BYTES);
            } finally {
               closeQuietly(output);
            }

            return;
         }

         throw new IOException("Could not find \"" + entryName + "\" in archive " + archiveFile.getAbsolutePath());
      } finally {
         closeQuietly(archive);
      }
   }

   /** Moves a completed temporary file into place. The destination is only ever created here. */
   static void publish(@NotNull File source, @NotNull File target) throws IOException {
      if (target.exists()) {
         throw new IOException("Refusing to overwrite the existing file " + target.getAbsolutePath());
      }

      try {
         Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException var4) {
         try {
            Files.move(source.toPath(), target.toPath());
         } catch (IOException var5) {
            throw new IOException("Could not move " + source.getAbsolutePath() + " to " + target.getAbsolutePath(), var5);
         }
      } catch (IOException var6) {
         throw new IOException("Could not move " + source.getAbsolutePath() + " to " + target.getAbsolutePath(), var6);
      }
   }

   private static File createTempFile(@Nullable File directory, @NotNull String name) throws IOException {
      try {
         return File.createTempFile(name + '.', ".part", directory);
      } catch (IOException var3) {
         throw new IOException("Could not create a temporary file next to " + name + " in " + directory, var3);
      }
   }

   private static void delete(@NotNull File file) {
      if (file.exists() && !file.delete()) {
         file.deleteOnExit();
      }
   }

   static void closeQuietly(@Nullable java.io.Closeable closeable) {
      if (closeable != null) {
         try {
            closeable.close();
         } catch (IOException var2) {
            // ignored
         }
      }
   }
}
