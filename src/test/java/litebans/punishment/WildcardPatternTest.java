package litebans.punishment;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import litebans.lib.kotlin.jvm.internal.DefaultConstructorMarker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * IP bans can be stored as SQL LIKE patterns, and the database matches them with {@code ? LIKE ip}.
 * The in-memory checks have to agree with that, otherwise a ban is enforced in one code path and
 * silently ignored in another.
 */
class WildcardPatternTest {
   private final WildcardPattern pattern = new WildcardPattern((DefaultConstructorMarker)null);

   @Test
   @DisplayName("plain values only match an identical value")
   void plainValuesMatchExactly() {
      assertTrue(pattern.checkString("1.2.3.4", "1.2.3.4"));
      assertFalse(pattern.checkString("1.2.3.4", "1.2.3.5"));
      assertFalse(pattern.checkString("1.2.3.4", null));
      assertFalse(pattern.checkString(null, "1.2.3.4"));

      assertTrue(pattern.checkBoolean(true, "1.2.3.4", "1.2.3.4", false));
      assertFalse(pattern.checkBoolean(true, "1.2.3.4", "1.2.3.5", false));
   }

   @Test
   @DisplayName("% matches any number of characters")
   void percentMatchesAnySequence() {
      assertTrue(pattern.checkBoolean(true, "192.168.%", "192.168.1.5", true));
      assertTrue(pattern.checkBoolean(true, "192.168.%", "192.168.255.255", true));
      assertTrue(pattern.checkBoolean(true, "%.%", "1.2.3.4", true));
      assertFalse(pattern.checkBoolean(true, "192.168.%", "192.169.1.5", true));
      assertFalse(pattern.checkBoolean(true, "192.168.1.%", "192.168.1", true));
   }

   @Test
   @DisplayName("_ matches exactly one character")
   void underscoreMatchesOneCharacter() {
      assertTrue(pattern.checkBoolean(true, "1.2.3._", "1.2.3.4", true));
      assertFalse(pattern.checkBoolean(true, "1.2.3._", "1.2.3.44", true));
      assertFalse(pattern.checkBoolean(true, "1.2.3._", "1.2.3.", true));
   }

   @Test
   @DisplayName("regex metacharacters in the pattern are matched literally")
   void regexMetacharactersAreLiteral() {
      // The dots of an IP address are wildcards in a regular expression but literals in SQL LIKE.
      // Before this was escaped, a pattern of 1.2.3.4 also matched 1a2b3c4, and a candidate value
      // containing regex syntax could be interpreted as part of the pattern.
      assertFalse(pattern.checkBoolean(true, "1.2.3.4", "1a2b3c4", true));
      assertFalse(pattern.checkBoolean(true, "1.2.3.4", "1121314", true));
      assertTrue(pattern.checkBoolean(true, "1.2.3.4", "1.2.3.4", true));

      assertFalse(pattern.checkBoolean(true, "1.2.3.4", "1.2.3.4x", true));
      assertFalse(pattern.checkBoolean(true, "10.0.%", "10x0y1.2.3.4", true));
   }

   @Test
   @DisplayName("a value is never interpreted as a pattern")
   void valueIsNotInterpretedAsPattern() {
      // A player cannot smuggle a wildcard in through the address being matched.
      assertFalse(pattern.checkBoolean(true, "1.2.3.4", "1.2.3.%", true));
   }

   @Test
   @DisplayName("wildcard matching is skipped when the entry is not flagged as a wildcard ban")
   void wildcardMatchingIsOptIn() {
      assertFalse(pattern.checkBoolean(true, "192.168.%", "192.168.1.5", false));
      assertFalse(pattern.checkBoolean(false, "192.168.%", "192.168.1.5", true));
   }

   @Test
   @DisplayName("null inputs never match")
   void nullInputsDoNotMatch() {
      assertFalse(pattern.checkBoolean(true, null, "1.2.3.4", true));
      assertFalse(pattern.checkBoolean(true, "1.2.3.4", null, true));
      assertFalse(pattern.checkBoolean(true, null, null, true));
   }

   @Test
   @DisplayName("wildcard detection only reports patterns")
   void wildcardDetection() {
      assertTrue(pattern.checkString("192.168.%"));
      assertTrue(pattern.checkString("1.2.3._"));
      assertFalse(pattern.checkString("192.168.1.5"));
      assertFalse(pattern.checkString(""));
      assertFalse(pattern.checkString(null));
   }
}
