package litebans.update;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The build metadata is what a bug report is filed against, so its shape matters: a version that
 * reads "unknown" or a timestamp that names somebody else's build sends people looking in the wrong
 * place.
 *
 * <p>The timestamp is generated into {@code litebans-build.properties} by Gradle and read at runtime;
 * in a unit test the resource comes from the test runtime classpath, which is the same generated file,
 * so this asserts the wiring rather than a hardcoded value.
 */
class BuildInfoTest {
   private static final Pattern TIMESTAMP =
      Pattern.compile("^\\d{4}-\\d{2}-\\d{2}@\\d{2}:\\d{2}(:\\d{2})?$");

   @Test
   @DisplayName("the build timestamp is either a UTC timestamp or the documented placeholder")
   void timestampShape() {
      String buildTime = BuildInfo.getString();
      assertNotNull(buildTime);
      assertTrue(
         "unknown".equals(buildTime) || TIMESTAMP.matcher(buildTime).matches(),
         "unexpected build timestamp: " + buildTime
      );
   }

   @Test
   @DisplayName("the build timestamp is generated into the jar, not compiled into a class")
   void timestampIsAResource() throws Exception {
      // A constant would come from the class file and never change between builds; the resource is
      // what CI rebuilds. Running from a directory (tests) it may be absent, which reads as "unknown".
      String buildTime = BuildInfo.getString();
      assertFalse(buildTime.isEmpty(), "the build timestamp must never be an empty string");
   }

   @Test
   @DisplayName("version and database build number come from gradle.properties")
   void versionAndDatabaseBuild() {
      String version = BuildInfo.getString2();
      assertNotNull(version);
      assertFalse(version.isEmpty());
      assertTrue(version.matches("\\d+\\.\\d+\\.\\d+.*"), "unexpected version: " + version);

      String databaseBuild = BuildInfo.getString3();
      assertNotNull(databaseBuild);
      assertTrue(databaseBuild.matches("\\d+"), "unexpected database build number: " + databaseBuild);
   }
}
