package litebans.punishment;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import litebans.lib.kotlin.jvm.internal.DefaultConstructorMarker;
import org.jetbrains.annotations.Nullable;

/**
 * Matches IP bans that were stored as SQL LIKE patterns (for example {@code 192.168.%}).
 *
 * <p>The database side matches with {@code ? LIKE ip} (see {@code SqlStorage}), so the in-memory
 * checks here must use exactly the same semantics: {@code %} matches any sequence of characters
 * and {@code _} matches exactly one character, while every other character - including regex
 * metacharacters such as {@code .} in an IP address - matches itself.
 *
 * <p>Building the pattern this way also keeps the candidate IP out of the regular expression,
 * so a value that contains regex syntax can never be interpreted as part of the pattern.
 */
public final class WildcardPattern {
   private static final int CACHE_LIMIT = 512;
   private static final Map<String, Pattern> cache = new ConcurrentHashMap<>();

   private WildcardPattern() {
   }

   public final boolean checkString(@Nullable String var1, @Nullable String var2) {
      return var1 != null && var1.equals(var2);
   }

   public final boolean checkBoolean(boolean var1, @Nullable String var2, @Nullable String var3, boolean var4) {
      if (!var1 || var2 == null || var3 == null) {
         return false;
      }

      if (var2.equals(var3)) {
         return true;
      }

      return var4 && toPattern(var2).matcher(var3).matches();
   }

   /** Returns whether the given value contains a SQL LIKE wildcard and therefore has to be treated as a pattern. */
   public final boolean checkString(@Nullable String var1) {
      return var1 != null && (var1.indexOf('%') >= 0 || var1.indexOf('_') >= 0);
   }

   private static Pattern toPattern(String var0) {
      Pattern var1 = cache.get(var0);
      if (var1 != null) {
         return var1;
      }

      StringBuilder var2 = new StringBuilder(var0.length() + 8);

      for (int var3 = 0; var3 < var0.length(); var3++) {
         char var4 = var0.charAt(var3);
         if (var4 == '%') {
            var2.append(".*");
         } else if (var4 == '_') {
            var2.append('.');
         } else {
            var2.append(Pattern.quote(String.valueOf(var4)));
         }
      }

      Pattern var5 = Pattern.compile(var2.toString());
      if (cache.size() >= CACHE_LIMIT) {
         cache.clear();
      }

      cache.put(var0, var5);
      return var5;
   }

   public WildcardPattern(DefaultConstructorMarker var1) {
      this();
   }
}
