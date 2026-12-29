package woodfarm;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/** The area, the 2x2 places found in it and the chest, remembered per server and dimension. */
final class Places {
    /** Each entry is the lowest block of the north west trunk column. */
    List<int[]> trees = new ArrayList<>();
    int[] chest;
    /** Two opposite corners, x y z x y z. */
    int[] area;

    private static final Gson GSON = new GsonBuilder().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("woodfarm.json");
    private static Map<String, Places> all;

    static Places here(Minecraft mc) {
        if (all == null) {
            all = new HashMap<>();
            try { if (Files.exists(FILE)) { Map<String, Places> read = GSON.fromJson(Files.readString(FILE), new TypeToken<Map<String, Places>>() {}.getType()); if (read != null) all.putAll(read); } }
            catch (IOException | RuntimeException e) { Bot.LOG.warn("Could not read {}", FILE, e); }
        }
        String world = mc.getCurrentServer() != null ? mc.getCurrentServer().ip : mc.getSingleplayerServer() != null ? "sp:" + mc.getSingleplayerServer().getWorldData().getLevelName() : "?";
        return all.computeIfAbsent(world + "|" + mc.level.dimension().identifier(), k -> new Places());
    }

    static void save() {
        try { Files.writeString(FILE, GSON.toJson(all)); } catch (IOException e) { Bot.LOG.warn("Could not write {}", FILE, e); }
    }

    static BlockPos pos(int[] a) { return new BlockPos(a[0], a[1], a[2]); }
    static int[] array(BlockPos p) { return new int[]{p.getX(), p.getY(), p.getZ()}; }
}
