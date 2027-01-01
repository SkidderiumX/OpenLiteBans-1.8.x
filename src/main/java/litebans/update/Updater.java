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
 * Downloads the runtime libraries and data files that are not bundled in the plugin jar
 * (JDBC drivers, the GeoIP API jars and database, SnakeYAML).
 *
 * <p>Downloads are restricted to HTTPS, use bounded connect/read timeouts and a hard size limit,
 * and are written to a temporary file before being moved into place so that a failed or
 * interrupted download can never leave a truncated file behind that would later be treated as
 * valid (and, for the checksummed call sites, rejected on every subsequent start).
 *
 * <p>Callers are responsible for verifying the SHA-256 checksum of the resulting file; see
 * {@link #getString(byte[])} and {@code DatabaseManager#loadDriverJar}.
 */
public final class Updater {
   /** Connect timeout for library downloads. Startup is blocked on this, so keep it short. */
   private static final int CONNECT_TIMEOUT_MILLIS = 15000;
   /** Read timeout for library downloads. */
   private static final int READ_TIMEOUT_MILLIS = 30000;
   /** Hard cap on a single downloaded file. The largest real target is the GeoIP country DB (~10 MB). */
   private static final long MAX_DOWNLOAD_BYTES = 64L * 1024L * 1024L;

   private Updater() {
   }

   public Updater(DefaultConstructorMarker var1) {
      this();
   }

   public final void handleString(@NotNull String var1, @NotNull String var2, @NotNull String var3, @NotNull Object[] var4) {
      try {
         File target = new File(var1);
         if (target.exists()) {
            return;
         }

         File directory = target.getParentFile();
         if (directory != null && !directory.exists() && !directory.mkdirs() && !directory.exists()) {
            throw new IOException("Could not create directory " + directory.getAbsolutePath());
         }

         URL source = new URL(var2);
         if (!"https".equalsIgnoreCase(source.getProtocol())) {
            throw new IOException(
               "Refusing to download " + var2 + " over " + source.getProtocol() + "; only https downloads are permitted."
            );
         }

         URLConnection connection = source.openConnection();
         connection.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
         connection.setReadTimeout(READ_TIMEOUT_MILLIS);
         connection.setRequestProperty("User-Agent", "LiteBans/" + BuildInfo.getString2());

         File temporary = new File(directory, target.getName() + ".download");
         boolean complete = false;
         try {
            copyWithLimit(connection.getInputStream(), temporary);

            if (isTarGz(var2)) {
               extractTarEntry(temporary, var3, target);
            } else {
               moveIntoPlace(temporary, target);
            }

            complete = true;
         } finally {
            delete(temporary);

            // Never leave a truncated or partially extracted file behind: callers treat the
            // presence of the file as "already downloaded" and would fail the checksum forever.
            if (!complete) {
               delete(target);
            }
         }
      } catch (IOException var5) {
         throw new RuntimeException(var5);
      }
   }

   public static void handleStringDefault(Updater var0, String var1, String var2, String var3, Object[] var4, int var5, Object var6) {
      if ((var5 & 4) != 0) {
         var3 = var1;
      }

      if ((var5 & 8) != 0) {
         var4 = new Object[0];
      }

      var0.handleString(var1, var2, var3, var4);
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

   private static boolean isTarGz(@NotNull String var0) {
      return var0.toLowerCase(Locale.ENGLISH).contains("tar.gz");
   }

   /** Copies the stream to a file, aborting if the response exceeds {@link #MAX_DOWNLOAD_BYTES}. */
   private static void copyWithLimit(@NotNull InputStream var0, @NotNull File var1) throws IOException {
      InputStream input = var0 instanceof BufferedInputStream ? var0 : new BufferedInputStream(var0, 8192);
      OutputStream output;

      try {
         output = new BufferedOutputStream(new FileOutputStream(var1), 8192);
      } catch (IOException var8) {
         input.close();
         throw var8;
      }

      try {
         byte[] buffer = new byte[8192];
         long total = 0L;
         int read;

         while ((read = input.read(buffer)) != -1) {
            total += (long)read;
            if (total > MAX_DOWNLOAD_BYTES) {
               throw new IOException(
                  "Download aborted: response exceeded the " + MAX_DOWNLOAD_BYTES + " byte limit."
               );
            }

            output.write(buffer, 0, read);
         }
      } finally {
         try {
            output.close();
         } finally {
            input.close();
         }
      }
   }

   /**
    * Extracts a single, named entry from a gzipped tar archive into {@code var2}.
    *
    * <p>Previously this only *validated* that the entry existed and then wrote the raw archive
    * bytes to the destination, which produced an unusable GeoLite2 database file.
    */
   private static void extractTarEntry(@NotNull File var0, @NotNull String var1, @NotNull File var2) throws IOException {
      TarArchiveInputStream archive = new TarArchiveInputStream(
         new GZIPInputStream(new BufferedInputStream(new FileInputStream(var0), 8192)), "UTF-8"
      );

      try {
         ArchiveEntry entry;

         while ((entry = archive.getArchiveEntry()) != null) {
            if (entry.isDirectory()) {
               continue;
            }

            String name = entry.getName();
            if (name == null || !(name.equals(var1) || name.endsWith('/' + var1))) {
               continue;
            }

            OutputStream output = new BufferedOutputStream(new FileOutputStream(var2), 8192);

            try {
               byte[] buffer = new byte[8192];
               long total = 0L;
               int read;

               while ((read = archive.read(buffer, 0, buffer.length)) != -1) {
                  total += (long)read;
                  if (total > MAX_DOWNLOAD_BYTES) {
                     throw new IOException(
                        "Extraction aborted: entry \"" + var1 + "\" exceeded the " + MAX_DOWNLOAD_BYTES + " byte limit."
                     );
                  }

                  output.write(buffer, 0, read);
               }
            } finally {
               output.close();
            }

            return;
         }

         throw new IOException("Could not find \"" + var1 + "\" in archive " + var0.getAbsolutePath());
      } finally {
         archive.close();
      }
   }

   private static void moveIntoPlace(@NotNull File var0, @NotNull File var1) throws IOException {
      try {
         Files.move(var0.toPath(), var1.toPath(), StandardCopyOption.REPLACE_EXISTING);
      } catch (IOException var4) {
         throw new IOException("Could not move " + var0.getAbsolutePath() + " to " + var1.getAbsolutePath(), var4);
      }
   }

   private static void delete(@NotNull File var0) {
      if (var0.exists() && !var0.delete()) {
         var0.deleteOnExit();
      }
   }
}
