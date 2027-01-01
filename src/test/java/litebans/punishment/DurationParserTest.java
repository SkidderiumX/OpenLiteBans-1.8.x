package litebans.punishment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import litebans.lib.kotlin.jvm.internal.DefaultConstructorMarker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Every {@code /ban 7d} style argument goes through this parser, and a wrong result is a
 * moderation incident (a "day" ban that lasts a week, or a temporary ban that becomes permanent).
 */
class DurationParserTest {
   private static final long SECOND = 1000L;
   private static final long MINUTE = 60L * SECOND;
   private static final long HOUR = 60L * MINUTE;
   private static final long DAY = 24L * HOUR;
   private static final long WEEK = 7L * DAY;

   private final DurationParser parser = new DurationParser((DefaultConstructorMarker)null);

   @Test
   @DisplayName("single-unit durations are converted to milliseconds")
   void parsesSingleUnits() {
      assertEquals((double)DAY, parser.getDouble("1d", -1.0), 1.0);
      assertEquals((double)HOUR, parser.getDouble("1h", -1.0), 1.0);
      assertEquals((double)MINUTE, parser.getDouble("1m", -1.0), 1.0);
      assertEquals((double)SECOND, parser.getDouble("1s", -1.0), 1.0);
      assertEquals(7.0 * DAY, parser.getDouble("7d", -1.0), 1.0);
   }

   @Test
   @DisplayName("standard abbreviations map onto the same length")
   void abbreviationsAgree() {
      assertEquals(parser.getDouble("1w", 0.0), parser.getDouble("7d", 0.0), 1.0);
      assertEquals(parser.getDouble("1d", 0.0), parser.getDouble("24h", 0.0), 1.0);
      assertEquals(parser.getDouble("2h", 0.0), parser.getDouble("120m", 0.0), 1.0);
      assertEquals(parser.getDouble("1h", 0.0), parser.getDouble("60min", 0.0), 1.0);
   }

   @Test
   @DisplayName("fractional durations are supported")
   void parsesFractions() {
      // "1.5d" used to fall through to the default (permanent) because the relocated Kotlin runtime
      // refuses to parse a number with a decimal point.
      assertEquals((double)HOUR + MINUTE * 30L, parser.getDouble("1.5h", -1.0), 1.0);
      assertEquals(12.0 * HOUR, parser.getDouble("0.5d", -1.0), 1.0);
      assertEquals(30.0 * MINUTE, parser.getDouble("0.5h", -1.0), 1.0);
      assertEquals(45.0 * SECOND, parser.getDouble("0.75m", -1.0), 1.0);
   }

   @Test
   @DisplayName("non-finite numbers are not treated as durations")
   void rejectsNonFinite() {
      assertEquals(-1.0, parser.getDouble("NaN", -1.0), 0.0);
      assertEquals(-1.0, parser.getDouble("1e9999", -1.0), 0.0);
   }

   @Test
   @DisplayName("a unit written as a separate word is honoured")
   void parsesSpacedUnits() {
      assertEquals(7.0 * DAY, parser.getDouble("7 days", -1.0), 1.0);
   }

   @Test
   @DisplayName("permanent markers parse as permanent (zero)")
   void parsesPermanent() {
      assertEquals(0.0, parser.getDouble("permanent", 123.0), 0.0);
      assertEquals(0.0, parser.getDouble("never", 123.0), 0.0);
   }

   @Test
   @DisplayName("unparseable durations fall back to the supplied default")
   void fallsBackToDefault() {
      assertEquals(1234.0, parser.getDouble("nonsense", 1234.0), 0.0);
      assertEquals(1234.0, parser.getDouble("", 1234.0), 0.0);
   }
}
