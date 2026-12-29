package woodfarm;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/** Numpad 7 marks the area and the chest, numpad 8 starts and stops. */
public class WoodFarm implements ClientModInitializer {
    public static final Bot BOT = new Bot();
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("woodfarm", "main"));

    private static KeyMapping key(String name, int code) { return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.woodfarm." + name, InputConstants.Type.KEYSYM, code, CATEGORY)); }

    @Override
    public void onInitializeClient() {
        KeyMapping mark = key("mark", InputConstants.KEY_NUMPAD7), start = key("start", InputConstants.KEY_NUMPAD8);
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            if (mc.player == null || mc.level == null || mc.gameMode == null || mc.isPaused()) return;
            while (mark.consumeClick()) BOT.mark(mc);
            while (start.consumeClick()) { if (BOT.running()) BOT.stop("Stopped."); else BOT.start(mc); }
            Remote.tick(mc, BOT);
            BOT.tick(mc);
        });
        ClientTickEvents.END_CLIENT_TICK.register(BOT::afterTick);
        ClientPlayConnectionEvents.DISCONNECT.register((h, mc) -> BOT.lost());
    }
}
