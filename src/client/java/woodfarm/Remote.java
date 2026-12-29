package woodfarm;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/** Help from outside through two files in the game folder: status.txt is written, command.txt is read (start, stop, goto x y z). */
final class Remote {
    private static final Path DIR = FabricLoader.getInstance().getGameDir().resolve("woodfarm"), ORDER = DIR.resolve("command.txt"), STATUS = DIR.resolve("status.txt");
    private static int ticks;

    static void tick(Minecraft mc, Bot bot) {
        if (++ticks % 20 != 0) return;
        try {
            Files.createDirectories(DIR);
            if (Files.exists(ORDER)) {
                String[] a = Files.readString(ORDER).trim().split("\\s+"); Files.delete(ORDER);
                Bot.LOG.info("order: {}", String.join(" ", a));
                switch (a[0]) {
                    case "start" -> bot.start(mc);
                    case "stop" -> bot.stop("Stopped by command.");
                    case "goto" -> bot.walk(new BlockPos(Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3])));
                    default -> Bot.LOG.warn("unknown order");
                }
            }
            var p = mc.player;
            Files.writeString(STATUS, String.format(Locale.ROOT, "%s%npos %.1f %.1f %.1f%nhealth %.0f food %d%nfelled %d planted %d%nlogs %d saplings %d free %d%n", bot.status(), p.getX(), p.getY(), p.getZ(), p.getHealth(), p.getFoodData().getFoodLevel(), bot.felled(), bot.planted(), Hands.count(mc, Hands.LOG), Hands.count(mc, Hands.SAPLING), Hands.free(mc)));
        } catch (IOException | RuntimeException e) { Bot.LOG.warn("remote", e); }
    }
}
