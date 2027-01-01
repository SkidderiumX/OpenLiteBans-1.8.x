package litebans.geoip;

import java.io.File;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import litebans.config.Config;
import litebans.core.LiteBansCore;
import litebans.lib.kotlin.text.Regex;
import litebans.lib.kotlin.text.StringsKt;
import litebans.update.ChecksumMismatchException;
import litebans.update.LibraryPins;
import litebans.update.Updater;

/**
 * Downloads the GeoIP API jars and the GeoLite2 Country database on first start.
 *
 * <p>Every jar is verified against the SHA-256 pinned in {@code geoip.download.api}; the pin is never
 * rewritten, because silently replacing an integrity check defeats the point of having one. When a pin
 * does not match, the plugin reports both hashes and the exact config.yml line to update.
 */
public final class GeoIpDownloader implements Runnable {
   /** Name of the database file inside the downloaded archive and inside the plugin folder. */
   public static final String DATABASE_NAME = "GeoLite2-Country.mmdb";

   public final LiteBansCore liteBansCore;
   public final File file;
   public final Config config;

   public GeoIpDownloader(LiteBansCore var1, File var2, Config var3) {
      this.liteBansCore = var1;
      this.file = var2;
      this.config = var3;
   }

   @Override
   public final void run() {
      try {
         Logger log = this.liteBansCore.platform.getLogger();
         File directory = this.file;
         Config config = this.config;
         LiteBansCore core = this.liteBansCore;
         if (!directory.exists() && !directory.mkdirs() && !directory.exists()) {
            log.severe("Could not create the GeoIP library folder: " + directory.getAbsolutePath());
            return;
         }

         File database = new File(directory, DATABASE_NAME);
         String[] apiUrls = config.getGeoipDownloadApi();
         if (apiUrls == null) {
            apiUrls = new String[0];
         }

         for (String warning : LibraryPins.checkGeoIp(apiUrls)) {
            log.warning(warning);
         }

         List<String> expectedJars = new ArrayList<String>();
         for (int index = 0; index < apiUrls.length; index++) {
            String spec = apiUrls[index];
            if (spec == null || spec.trim().isEmpty()) {
               continue;
            }

            // Entries look like "<url>:<sha256>". The scheme separator is skipped by the negative
            // lookahead so that only the checksum separator splits the entry.
            List parts = new Regex(":(?!(//))").getList(spec, 2);
            String url = parts.isEmpty() ? null : (String)parts.get(0);
            String checksum = parts.size() > 1 ? (String)parts.get(1) : null;

            if (url == null || url.trim().isEmpty()) {
               log.severe("Ignoring malformed entry in geoip.download.api: '" + spec + "'. Expected format: <url>:<sha256>");
               continue;
            }

            String fileName = fileNameOf(url, "geoip-api-" + index + ".jar");
            expectedJars.add(fileName);
            File target = new File(directory, fileName);
            if (target.isFile()) {
               continue;
            }

            if (checksum == null || checksum.trim().isEmpty()) {
               log.warning("No SHA-256 checksum is configured for " + url + "; the download will not be verified.");
            }

            log.info("Downloading GeoIP library " + fileName + '…');

            try {
               core.updater.download(target.getAbsolutePath(), url, fileName, checksum);
            } catch (ChecksumMismatchException var14) {
               log.severe("The GeoIP library " + url + " does not match the checksum pinned in geoip.download.api.");
               log.severe(var14.getMessage());
               log.severe("If you upgraded from an older version, replace that geoip.download.api entry with the line documented in README.md.");
            } catch (Exception var15) {
               log.severe("GeoIP library download failed: " + url + " (" + var15.getMessage() + ')');
            }
         }

         if (!database.isFile()) {
            log.info("Downloading GeoIP database (" + DATABASE_NAME + ")...");

            if (StringsKt.checkCharSequence3(config.getGeoipDownloadDb(), "YOUR_LICENSE_KEY", false, 2, null)
               || StringsKt.checkCharSequence3(config.getGeoipDownloadDb(), "/geolite.maxmind.", false, 2, null)) {
               log.warning("GeoIP download URL has not yet been configured.");
               log.warning("https://gitlab.com/ruany/LiteBans/-/wikis/GeoIP#geoip-download-issue");
               return;
            }

            try {
               core.updater.download(database.getAbsolutePath(), config.getGeoipDownloadDb(), DATABASE_NAME, null);
            } catch (Exception var13) {
               log.severe("GeoIP database download failed: " + var13.getMessage());
            }
         }

         if (!database.isFile()) {
            log.warning("GeoIP database is not available; country lookups will be disabled.");
            return;
         }

         core.setGeoIp(new GeoIp(core.platform, directory, database, expectedJars.toArray(new String[0])));
      } catch (Exception var20) {
         this.liteBansCore.logException(var20);
      }
   }

   /** @return the file name a download URL ends with, or {@code fallback} when the URL has no path. */
   public static String fileNameOf(String url, String fallback) {
      if (url == null) {
         return fallback;
      }

      String path;
      try {
         // The path, not the raw string: a host such as "example.com" is not a file name, and a query
         // string (the MaxMind download uses one) is not part of the name either.
         path = new URL(url.trim()).getPath();
      } catch (MalformedURLException var5) {
         return fallback;
      }

      int lastSlash = path.lastIndexOf('/');
      String name = lastSlash >= 0 && lastSlash < path.length() - 1 ? path.substring(lastSlash + 1) : fallback;
      return name.isEmpty() ? fallback : name;
   }
}
