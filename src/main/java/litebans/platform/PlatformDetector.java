package litebans.platform;

import litebans.chat.BungeeLegacyComponentParser;
import org.bukkit.entity.Player;
import org.bukkit.entity.Player.Spigot;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;

/**
 * Capability probes for the platform the plugin happens to run on.
 *
 * <p>The flags are resolved once, in the static initialiser, from the classes that are actually
 * present. Their historical names are kept because they are part of the plugin's internal surface
 * used across many call sites; use the documented meaning below rather than the number.
 */
public class PlatformDetector {
   /** {@code net.md_5.bungee.api.chat.BaseComponent} is on the classpath, so chat components can be sent directly. */
   private static boolean flag2 = ClassLoadDiagnostics.checkString("net.md_5.bungee.api.chat.BaseComponent");

   /** Folia (or a compatible fork) is detected: the scheduler model differs and there is no primary thread. */
   private static boolean flag3 = false;

   /** {@code AsyncPlayerPreLoginEvent#kickMessage} exists (MC 1.19.3+), so pre-login kicks can carry a component. */
   private static boolean flag4 = false;

   /** @see #flag2 */
   public static boolean isFlag2() {
      return flag2;
   }

   /** @see #flag3 */
   public static boolean isFlag3() {
      return flag3;
   }

   /** @see #flag4 */
   public static boolean isFlag4() {
      return flag4;
   }

   public static void handlePlayer(Player var0, String var1) {
      Spigot var2 = var0.spigot();
      var2.sendMessage(BungeeLegacyComponentParser.getBaseComponentArray2(var1));
   }

   static {
      try {
         AsyncPlayerPreLoginEvent.class.getMethod("kickMessage");
         flag4 = true;
         Class.forName("io.papermc.paper.threadedregions.scheduler.RegionScheduler");
         int var0 = Thread.activeCount();
         Thread[] var1 = new Thread[var0];
         Thread.enumerate(var1);

         for (Thread var5 : var1) {
            if (var5 != null && var5.getName().startsWith("Folia Watchdog")) {
               flag3 = true;
            }
         }
      } catch (ReflectiveOperationException | LinkageError var6) {
         // Not available on this platform; the flags keep their defaults.
      }
   }
}
