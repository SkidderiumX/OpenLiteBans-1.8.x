package litebans.database;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Builds the JDBC URL for the configured database driver.
 *
 * <p>Every supported driver has its own URL syntax and its own set of connection properties, and
 * those sets do not overlap: {@code useSSL} only means something to MySQL Connector/J,
 * {@code sslmode} only means something to PostgreSQL, and H2/SQLite are file databases that must
 * never receive either. The previous implementation appended {@code sql.options} to every URL with a
 * single hardcoded exception for the two exact strings older releases shipped, which meant that any
 * other {@code sql.options} value silently corrupted the H2 URL (the options were glued to the
 * database path, creating a database with a different name).
 *
 * <p>This class therefore builds the URL per driver:
 *
 * <ul>
 *   <li>H2 - {@code jdbc:h2://<path>}; {@code sql.options} is only honoured when it is written in H2
 *       syntax ({@code ;KEY=VALUE}), because MySQL/PostgreSQL properties would otherwise become part
 *       of the database path.
 *   <li>SQLite - {@code jdbc:sqlite:<path>}; connection properties are not supported at all.
 *   <li>MySQL/MariaDB/PostgreSQL - {@code jdbc:<driver>://<address>/<database>?<options>}, where
 *       transport security is expressed with the driver's own property ({@code sslMode} for the
 *       MySQL family, {@code sslmode} for PostgreSQL).
 * </ul>
 *
 * <p>Administrator configuration is never overwritten: a transport security property that is already
 * present in {@code sql.options} wins, and the conflict is reported through {@link Built#getWarnings()}
 * instead of being applied silently.
 */
public final class SqlConnectionUrl {
   /** Driver name for the embedded H2 database (the default). */
   public static final String H2 = "h2";
   /** Driver name for the embedded SQLite database (imports only). */
   public static final String SQLITE = "sqlite";
   /** Driver name for MySQL. */
   public static final String MYSQL = "mysql";
   /** Driver name for MariaDB. */
   public static final String MARIADB = "mariadb";
   /** Normalized driver name for PostgreSQL ({@code pgsql} is an accepted alias). */
   public static final String POSTGRESQL = "postgresql";

   private static final String[] H2_TRAILER = {";TRACE_LEVEL_FILE=0", ";TRACE_LEVEL_SYSTEM_OUT=0"};

   /** Properties that only make sense for MySQL/MariaDB and must never reach another driver. */
   private static final String[] MYSQL_ONLY_KEYS = {
      "usessl", "requiressl", "verifyservercertificate", "sslmode", "servertimezone", "connectiontimezone",
      "autoreconnect", "useunicode", "characterencoding", "charactersetresults", "connectioncollation",
      "cacheprepstmts", "useserverprepstmts", "timezone", "allowpublickeyretrieval"
   };

   /** Properties that only make sense for PostgreSQL. */
   private static final String[] POSTGRES_ONLY_KEYS = {"sslmode", "sslrootcert", "sslcert", "sslkey", "ssl", "sslpassword"};

   private SqlConnectionUrl() {
   }

   /** Transport security requested through {@code sql.tls}. */
   public enum TlsMode {
      /** No transport encryption. Only for loopback or otherwise trusted networks. */
      DISABLED("disabled"),
      /** Use the driver's own default, which asks for TLS when the server offers it. */
      PREFERRED("preferred"),
      /** Require an encrypted connection; the server certificate is not validated. */
      REQUIRED("required"),
      /** Require encryption and a certificate signed by a trusted CA; the host name is not checked. */
      VERIFY_CA("verify_ca"),
      /** Require encryption, a CA-signed certificate and a matching host name. */
      VERIFY_FULL("verify_full");

      private final String configName;

      TlsMode(String configName) {
         this.configName = configName;
      }

      /** The value used in {@code config.yml}. */
      @NotNull
      public String configName() {
         return this.configName;
      }

      /** @return the mode matching {@code value}, or {@code fallback} when it is null, empty or unknown. */
      @NotNull
      public static TlsMode fromString(@Nullable String value, @NotNull TlsMode fallback) {
         TlsMode mode = parse(value);
         return mode == null ? fallback : mode;
      }

      /** @return the mode matching {@code value}, or {@code null} when it is null, empty or unknown. */
      @Nullable
      public static TlsMode parse(@Nullable String value) {
         if (value == null) {
            return null;
         }

         String normalized = value.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
         if (normalized.isEmpty()) {
            return null;
         }

         if (normalized.equals("disabled") || normalized.equals("disable") || normalized.equals("off")
            || normalized.equals("none") || normalized.equals("no")) {
            return DISABLED;
         } else if (normalized.equals("preferred") || normalized.equals("prefer") || normalized.equals("auto")
            || normalized.equals("default")) {
            return PREFERRED;
         } else if (normalized.equals("required") || normalized.equals("require") || normalized.equals("on")
            || normalized.equals("yes") || normalized.equals("trust")) {
            return REQUIRED;
         } else if (normalized.equals("verify_ca") || normalized.equals("verifyca") || normalized.equals("ca")) {
            return VERIFY_CA;
         } else if (normalized.equals("verify_full") || normalized.equals("verifyfull")
            || normalized.equals("verify_identity") || normalized.equals("verifyidentity") || normalized.equals("full")) {
            return VERIFY_FULL;
         } else {
            return null;
         }
      }
   }

   /** The result of {@link #build}: the JDBC URL plus any warnings that should be logged. */
   public static final class Built {
      private final String url;
      private final List<String> warnings;

      Built(String url, List<String> warnings) {
         this.url = url;
         this.warnings = Collections.unmodifiableList(new ArrayList<String>(warnings));
      }

      /** The URL to hand to the JDBC driver. */
      @NotNull
      public String getUrl() {
         return this.url;
      }

      /** Human readable problems detected while building the URL; empty when everything is consistent. */
      @NotNull
      public List<String> getWarnings() {
         return this.warnings;
      }

      @Override
      public String toString() {
         return this.url;
      }
   }

   /** @return the driver name with aliases resolved and case removed. */
   @NotNull
   public static String normalizeDriver(@Nullable String driver) {
      String normalized = driver == null ? "" : driver.trim().toLowerCase(Locale.ROOT);
      if (normalized.equals("pgsql") || normalized.equals("postgres")) {
         return POSTGRESQL;
      } else {
         return normalized;
      }
   }

   /** @return true for file databases, which take no connection properties and no database name. */
   public static boolean isEmbedded(@Nullable String driver) {
      String normalized = normalizeDriver(driver);
      return normalized.equals(H2) || normalized.equals(SQLITE);
   }

   /** @return true for the MySQL/MariaDB drivers, which share Connector/J style connection properties. */
   public static boolean isMySqlFamily(@Nullable String driver) {
      String normalized = normalizeDriver(driver);
      return normalized.equals(MYSQL) || normalized.equals(MARIADB);
   }

   /** @return true when the driver name maps onto a supported server database. */
   public static boolean isSupported(@Nullable String driver) {
      String normalized = normalizeDriver(driver);
      return normalized.equals(H2) || normalized.equals(SQLITE) || normalized.equals(MYSQL)
         || normalized.equals(MARIADB) || normalized.equals(POSTGRESQL);
   }

   /**
    * Builds the JDBC URL.
    *
    * @param driver   the configured driver name ({@code h2}, {@code sqlite}, {@code mysql}, {@code mariadb}, {@code pgsql}/{@code postgresql})
    * @param address  the host and port for server databases, or the file path (without extension) for file databases
    * @param database the database name; ignored for file databases
    * @param options  {@code sql.options} as configured, may be empty
    * @param tls      the requested transport security, {@code null} meaning {@link TlsMode#PREFERRED}
    * @throws IllegalArgumentException when the driver is not supported or cannot be described by these inputs
    */
   @NotNull
   public static Built build(
      @Nullable String driver, @Nullable String address, @Nullable String database, @Nullable String options, @Nullable TlsMode tls
   ) {
      String name = normalizeDriver(driver);
      TlsMode mode = tls == null ? TlsMode.PREFERRED : tls;
      List<String> warnings = new ArrayList<String>();
      String rawOptions = options == null ? "" : options.trim();
      if (address == null || address.trim().isEmpty()) {
         throw new IllegalArgumentException("The database address is empty.");
      }

      String host = address.trim();
      if (name.equals(H2)) {
         StringBuilder url = new StringBuilder("jdbc:h2://").append(host);
         appendH2Options(url, rawOptions, warnings);
         for (String trailer : H2_TRAILER) {
            url.append(trailer);
         }

         return new Built(url.toString(), warnings);
      } else if (name.equals(SQLITE)) {
         if (!rawOptions.isEmpty()) {
            warnings.add(
               "sql.options is ignored for SQLite ('"
                  + rawOptions
                  + "'); SQLite is a file database and does not accept connection properties. The database file is "
                  + host
                  + '.'
            );
         }

         return new Built("jdbc:sqlite:" + host, warnings);
      } else if (!name.equals(MYSQL) && !name.equals(MARIADB) && !name.equals(POSTGRESQL)) {
         throw new IllegalArgumentException("Unknown database driver '" + driver + "'.");
      } else {
         String base = "jdbc:" + name + "://" + host + '/' + (database == null ? "" : database.trim());
         List<String> properties = splitOptions(rawOptions);
         applyTransportSecurity(name, properties, mode, warnings);
         String url = properties.isEmpty() ? base : base + '?' + join(properties);
         return new Built(url, warnings);
      }
   }

   /** Appends {@code sql.options} to an H2 URL when (and only when) it is written in H2 syntax. */
   private static void appendH2Options(StringBuilder url, String rawOptions, List<String> warnings) {
      if (rawOptions.isEmpty()) {
         return;
      }

      String options = rawOptions;
      if (options.charAt(0) == '?') {
         options = options.substring(1);
      }

      if (options.isEmpty()) {
         return;
      }

      if (options.charAt(0) == ';') {
         url.append(options);
         return;
      }

      if (looksLikeForeignOptions(options, MYSQL_ONLY_KEYS) || looksLikeForeignOptions(options, POSTGRES_ONLY_KEYS)) {
         warnings.add(
            "sql.options ('"
               + rawOptions
               + "') contains MySQL/PostgreSQL connection properties, which do not apply to H2 and are ignored. "
               + "The H2 database location is unaffected. Remove the line, or use H2 syntax (';KEY=VALUE') if you really "
               + "meant to configure H2."
         );
         return;
      }

      // No ';' prefix but no foreign keys either: treat it as H2 settings, which is what it was meant to be.
      url.append(';').append(options.replace("&", ";"));
   }

   /** @return true when {@code options} contains a key from {@code keys} (either as {@code &} or {@code ;} separated pairs). */
   private static boolean looksLikeForeignOptions(String options, String[] keys) {
      for (String token : splitTokens(options)) {
         String key = keyOf(token);
         if (key != null) {
            for (String candidate : keys) {
               if (key.equals(candidate)) {
                  return true;
               }
            }
         }
      }

      return false;
   }

   /** Splits {@code sql.options} into individual {@code key=value} tokens. */
   private static List<String> splitOptions(String rawOptions) {
      List<String> properties = new ArrayList<String>();
      if (rawOptions.isEmpty()) {
         return properties;
      }

      String options = rawOptions;
      if (options.charAt(0) == '?') {
         options = options.substring(1);
      } else if (options.charAt(0) == ';') {
         options = options.substring(1);
      }

      for (String token : splitTokens(options)) {
         if (!token.isEmpty()) {
            properties.add(token);
         }
      }

      return properties;
   }

   /** Splits on both {@code &} (JDBC property syntax) and {@code ;} (H2/MySQL URL suffix syntax). */
   private static List<String> splitTokens(String options) {
      List<String> tokens = new ArrayList<String>();
      StringBuilder current = new StringBuilder();
      for (int i = 0; i < options.length(); i++) {
         char c = options.charAt(i);
         if (c == '&' || c == ';') {
            addToken(tokens, current);
         } else {
            current.append(c);
         }
      }

      addToken(tokens, current);
      return tokens;
   }

   private static void addToken(List<String> tokens, StringBuilder buffer) {
      String token = buffer.toString().trim();
      buffer.setLength(0);
      if (!token.isEmpty() && token.indexOf('=') > 0) {
         tokens.add(token);
      }
   }

   @Nullable
   private static String keyOf(String token) {
      int index = token.indexOf('=');
      return index <= 0 ? null : token.substring(0, index).trim().toLowerCase(Locale.ROOT);
   }

   @Nullable
   private static String valueOf(String token) {
      int index = token.indexOf('=');
      return index < 0 ? null : token.substring(index + 1).trim();
   }

   private static String join(List<String> properties) {
      StringBuilder builder = new StringBuilder();
      for (String property : properties) {
         if (builder.length() > 0) {
            builder.append('&');
         }

         builder.append(property);
      }

      return builder.toString();
   }

   /** The property a driver uses to describe transport security. */
   private static String tlsKeyOf(String driver) {
      return driver.equals(POSTGRESQL) ? "sslmode" : "sslMode";
   }

   /** @return the value {@code mode} maps onto for {@code driver}, or null when the driver default is used. */
   @Nullable
   private static String tlsValueOf(String driver, TlsMode mode) {
      if (driver.equals(POSTGRESQL)) {
         switch (mode) {
            case DISABLED:
               return "disable";
            case REQUIRED:
               return "require";
            case VERIFY_CA:
               return "verify-ca";
            case VERIFY_FULL:
               return "verify-full";
            default:
               return null;
         }
      } else if (driver.equals(MARIADB)) {
         switch (mode) {
            case DISABLED:
               return "DISABLE";
            case REQUIRED:
               // MariaDB Connector/J has no "prefer": TRUST encrypts without validating the certificate.
               return "TRUST";
            case VERIFY_CA:
               return "VERIFY_CA";
            case VERIFY_FULL:
               return "VERIFY_FULL";
            default:
               return null;
         }
      } else {
         switch (mode) {
            case DISABLED:
               return "DISABLED";
            case REQUIRED:
               return "REQUIRED";
            case VERIFY_CA:
               return "VERIFY_CA";
            case VERIFY_FULL:
               return "VERIFY_IDENTITY";
            default:
               return null;
         }
      }
   }

   private static void applyTransportSecurity(String driver, List<String> properties, TlsMode mode, List<String> warnings) {
      String tlsKey = tlsKeyOf(driver);
      String explicit = null;
      for (String property : properties) {
         String key = keyOf(property);
         if (key != null && (key.equals(tlsKey.toLowerCase(Locale.ROOT)) || isLegacyTlsKey(driver, key))) {
            explicit = property;
            break;
         }
      }

      if (explicit != null) {
         if (mode != TlsMode.PREFERRED && !matchesMode(driver, explicit, mode)) {
            warnings.add(
               "sql.tls is set to '"
                  + mode.configName()
                  + "', but sql.options already sets '"
                  + explicit
                  + "'. sql.options wins (administrator configuration is never overwritten), so the connection may not use "
                  + "the requested transport security. Remove the TLS property from sql.options to let sql.tls decide."
            );
         }

         return;
      }

      String value = tlsValueOf(driver, mode);
      if (value != null) {
         properties.add(tlsKey + '=' + value);
      }
   }

   private static boolean isLegacyTlsKey(String driver, String key) {
      if (driver.equals(POSTGRESQL)) {
         return key.equals("ssl");
      } else {
         return key.equals("usessl") || key.equals("requiressl") || key.equals("verifyservercertificate");
      }
   }

   /** @return true when an already configured property already satisfies {@code mode}. */
   private static boolean matchesMode(String driver, String property, TlsMode mode) {
      String value = valueOf(property);
      if (value == null) {
         return false;
      }

      String normalized = value.trim().toLowerCase(Locale.ROOT).replace('-', '_');
      TlsMode actual;
      if (normalized.equals("true") || normalized.equals("yes") || normalized.equals("required")) {
         actual = TlsMode.REQUIRED;
      } else if (normalized.equals("verify_ca") || normalized.equals("verifyca")) {
         actual = TlsMode.VERIFY_CA;
      } else if (normalized.equals("verify_identity") || normalized.equals("verify_full") || normalized.equals("verifyfull")) {
         actual = TlsMode.VERIFY_FULL;
      } else if (normalized.equals("prefer") || normalized.equals("preferred") || normalized.equals("trust")) {
         actual = TlsMode.PREFERRED;
      } else {
         actual = TlsMode.DISABLED;
      }

      if (mode == TlsMode.DISABLED) {
         return actual == TlsMode.DISABLED;
      } else if (mode == TlsMode.PREFERRED) {
         return true;
      } else if (mode == TlsMode.REQUIRED) {
         return actual == TlsMode.REQUIRED || actual == TlsMode.VERIFY_CA || actual == TlsMode.VERIFY_FULL;
      } else if (mode == TlsMode.VERIFY_CA) {
         return actual == TlsMode.VERIFY_CA || actual == TlsMode.VERIFY_FULL;
      } else {
         return actual == TlsMode.VERIFY_FULL;
      }
   }

   /**
    * @return a warning when the resulting connection will not be encrypted, or null when transport
    *         security is (or may be) in use
    */
   @Nullable
   public static String unencryptedWarning(@Nullable String driver, @Nullable String url, @Nullable TlsMode tls) {
      if (url == null || isEmbedded(driver)) {
         return null;
      }

      String name = normalizeDriver(driver);
      String lower = url.toLowerCase(Locale.ROOT);
      boolean plaintext;
      if (name.equals(POSTGRESQL)) {
         plaintext = lower.contains("sslmode=disable") || lower.contains("ssl=false");
      } else {
         plaintext = lower.contains("usessl=false") || lower.contains("sslmode=disabled") || lower.contains("sslmode=disable")
            || lower.contains("requiressl=false");
      }

      if (!plaintext) {
         return null;
      }

      TlsMode mode = tls == null ? TlsMode.PREFERRED : tls;
      return "The " + name + " connection is not encrypted (sql.options disables TLS), so the database password, player IP "
         + "addresses and the punishment history are sent in cleartext. "
         + (mode == TlsMode.DISABLED ? "" : "sql.tls is '" + mode.configName() + "'; remove the TLS property from sql.options to enforce it.");
   }
}
