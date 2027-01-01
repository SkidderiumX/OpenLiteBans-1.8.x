package litebans.geoip;

import java.io.File;
import java.util.List;
import java.util.logging.Logger;
import litebans.config.Config;
import litebans.core.LiteBansCore;
import litebans.lib.kotlin.io.FilesKt;
import litebans.lib.kotlin.text.Regex;
import litebans.lib.kotlin.text.StringsKt;
import litebans.update.ChecksumMismatchException;
import litebans.update.Updater;

public final class GeoIpDownloader implements Runnable {
   /**
    * Checksum of the geoip2 jar as shipped by previous versions. Administrators that still carry
    * this value in their config are told to update it instead of having it rewritten silently -
    * silently overriding a configured integrity check defeats the point of having one.
    */
   private static final String LEGACY_GEOIP2_CHECKSUM = "d4f611abd54f725c67ade1983e5637140fac151dbbbe223ce894b7100d2a090c";
   private static final String CURRENT_GEOIP2_CHECKSUM = "81035e738fc392bcfb00be5d39f50fde56692ba305b21338412da9c0fc98e3fb";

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
         File[] existing = directory.listFiles();
         String databaseName = "GeoLite2-Country.mmdb";
         File database = new File(directory, databaseName);
         String[] apiUrls = config.getGeoipDownloadApi();

         if (existing == null || existing.length < apiUrls.length + 1 || !database.exists()) {
            log.info("Downloading GeoIP API...");

            for (int index = 0; index < apiUrls.length; index++) {
               String spec = apiUrls[index];
               if (spec == null || spec.trim().isEmpty()) {
                  continue;
               }

               // Entries look like "<url>:<sha256>". The scheme separator is skipped by the
               // negative lookahead so that only the checksum separator splits the entry.
               List parts = new Regex(":(?!(//))").getList(spec, 2);
               String url = parts.isEmpty() ? null : (String)parts.get(0);
               String checksum = parts.size() > 1 ? (String)parts.get(1) : null;

               if (url == null || url.trim().isEmpty()) {
                  log.severe("Ignoring malformed entry in geoip.download.api: '" + spec + "'. Expected format: <url>:<sha256>");
                  continue;
               }

               if (LEGACY_GEOIP2_CHECKSUM.equals(checksum)) {
                  log.warning(
                     "geoip.download.api contains an outdated checksum for "
                        + url
                        + "; update it to "
                        + CURRENT_GEOIP2_CHECKSUM
                        + " in config.yml."
                  );
                  checksum = CURRENT_GEOIP2_CHECKSUM;
               } else if (checksum == null) {
                  log.warning("No SHA-256 checksum is configured for " + url + "; the download will not be verified.");
               }

               int lastSlash = url.lastIndexOf('/');
               String fileName = lastSlash >= 0 && lastSlash < url.length() - 1 ? url.substring(lastSlash + 1) : "geoip-api-" + index + ".jar";
               String target = directory.getAbsolutePath() + File.separator + fileName;
               Updater.handleStringDefault(LiteBansCore.updater, target, url, null, null, 12, null);

               File downloaded = new File(target);
               if (!downloaded.isFile()) {
                  log.severe("GeoIP API download failed: " + url);
                  continue;
               }

               String actual = LiteBansCore.updater.getString(FilesKt.getByteArray(downloaded));
               if (checksum != null && !actual.equals(checksum)) {
                  downloaded.delete();
                  throw new ChecksumMismatchException(downloaded, checksum, actual);
               }
            }

            if (!database.exists()) {
               log.info("Downloading GeoIP database (" + databaseName + ")...");

               if (StringsKt.checkCharSequence3(config.getGeoipDownloadDb(), "YOUR_LICENSE_KEY", false, 2, null)
                  || StringsKt.checkCharSequence3(config.getGeoipDownloadDb(), "/geolite.maxmind.", false, 2, null)) {
                  log.warning("GeoIP download URL has not yet been configured.");
                  log.warning("https://gitlab.com/ruany/LiteBans/-/wikis/GeoIP#geoip-download-issue");
                  return;
               }

               Updater.handleStringDefault(LiteBansCore.updater, database.getAbsolutePath(), config.getGeoipDownloadDb(), databaseName, null, 8, null);
            }
         }

         core.setGeoIp(new GeoIp(core.platform, directory, database));
      } catch (Exception var20) {
         this.liteBansCore.logException(var20);
      }
   }
}
