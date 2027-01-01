package litebans.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import litebans.lib.kotlin.jvm.internal.DefaultConstructorMarker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Server version strings come straight from the platform and are used to gate protocol features,
 * so parsing them has to be predictable for every shape a server reports.
 */
class VersionTest {
   private static final Integer[] DEFAULTS = new Integer[]{1, 21, 5};

   private final VersionParser parser = new VersionParser((DefaultConstructorMarker)null);

   @Test
   @DisplayName("plain dotted versions are parsed")
   void parsesPlainVersions() {
      assertEquals("1.8.9", parser.getVersion("1.8.9", DEFAULTS).toString());
      assertEquals("1.20.4", parser.getVersion("1.20.4", DEFAULTS).toString());
   }

   @Test
   @DisplayName("a +build suffix is treated as the Minecraft version")
   void parsesBuildSuffix() {
      // e.g. Fabric API versions such as 0.83.0+1.20.1
      assertEquals("1.20.1", parser.getVersion("0.83.0+1.20.1", DEFAULTS).toString());
   }

   @Test
   @DisplayName("a -qualifier suffix is dropped")
   void parsesQualifierSuffix() {
      assertEquals("1.20.4", parser.getVersion("1.20.4-rc1", DEFAULTS).toString());
   }

   @Test
   @DisplayName("unparseable versions fall back to the supplied defaults")
   void fallsBackToDefaults() {
      assertEquals("1.21.5", parser.getVersion("unknown", DEFAULTS).toString());
   }

   @Test
   @DisplayName("checkInt compares major, minor and patch")
   void comparesVersions() {
      assertTrue(new Version(1, 21, 5).checkInt(1, 21, 5));
      assertTrue(new Version(1, 21, 6).checkInt(1, 21, 5));
      assertTrue(new Version(1, 22, 0).checkInt(1, 21, 5));
      assertTrue(new Version(2, 0, 0).checkInt(1, 21, 5));

      assertFalse(new Version(1, 21, 4).checkInt(1, 21, 5));
      assertFalse(new Version(1, 20, 9).checkInt(1, 21, 5));
   }

   @Test
   @DisplayName("build numbers are rendered with a # prefix")
   void rendersBuildNumbers() {
      assertEquals("#1199", new Version(1199, 0, 0).toString());
      assertEquals("1.8.9", new Version(1, 8, 9).toString());
   }
}
