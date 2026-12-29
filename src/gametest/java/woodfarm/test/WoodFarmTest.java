package woodfarm.test;

import woodfarm.WoodFarm;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.world.phys.Vec3;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.*;

/** Plays the mod in the real game, one scene per run. */
public class WoodFarmTest implements FabricClientGameTest {
    ClientGameTestContext ctx; TestServerContext server; int gy, shot;

    @Override
    public void runTest(ClientGameTestContext c) {
        ctx = c;
        ctx.runOnClient(mc -> mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0));
        try { java.nio.file.Files.deleteIfExists(net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("woodfarm.json")); } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        TestSingleplayerContext world = ctx.worldBuilder().create();
        server = world.getServer();
        cmd("gamerule minecraft:send_command_feedback false", "time set noon", "gamerule minecraft:advance_time false", "gamerule minecraft:spawn_mobs false", "gamerule minecraft:show_advancement_messages false", "difficulty normal", "gamemode survival @a", "tp @a 0.5 ~ 0.5 0 0");
        ctx.waitTicks(20);
        gy = ctx.computeOnClient(mc -> mc.player.blockPosition().getY());
        String phase = System.getProperty("woodfarm.test", "fell");
        cmd("clear @a", "give @a diamond_sword", "give @a diamond_pickaxe", phase.equals("fell") ? "give @a diamond_axe" : "give @a diamond_axe[enchantments={efficiency:5}]", "give @a bread 17", phase.equals("fell") ? "say no saplings" : "give @a spruce_sapling 8");
        switch (phase) {
            case "fell" -> fell(); case "regrow" -> regrow(); case "fall" -> fall(); case "small" -> small(); case "broken" -> broken(); case "stops" -> stops(); case "setup" -> setup(false); case "film" -> setup(true); case "night" -> night(); case "chest" -> chest(); case "hole" -> hole();
            case "danger" -> danger();
            default -> throw new IllegalArgumentException(phase);
        }
        world.close();
    }

    void cmd(String... l) { for (String s : l) server.runCommand(s); }
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); }
    void pic(String n) { ctx.takeScreenshot(String.format("%02d-%s", shot++, n)); }
    String status() { return ctx.computeOnClient(mc -> mc.player == null ? "no player" : WoodFarm.BOT.status() + " felled " + WoodFarm.BOT.felled() + " planted " + WoodFarm.BOT.planted() + " at " + mc.player.position() + " hp " + mc.player.getHealth()); }

    boolean until(String what, int ticks, Predicate<Minecraft> p) {
        for (int t = 0; t < ticks; t += 5) {
            if (ctx.computeOnClient(p::test)) { check(what + " after " + t + " ticks", true); return true; }
            if (t % 400 == 0) System.out.println("INFO " + t + " " + status());
            ctx.waitTicks(5);
        }
        check(what + " | " + status(), false); pic("timeout"); return false;
    }

    /** Grows a real mega spruce with its north west trunk column at x, z. */
    void tree(int x, int z) {
        for (int i = 0; i < 20; i++) {
            cmd("place feature minecraft:mega_spruce " + x + " " + gy + " " + z); ctx.waitTicks(3);
            if (ctx.computeOnClient(mc -> mc.level.getBlockState(new BlockPos(x, gy, z)).is(Blocks.SPRUCE_LOG))) return;
        }
        throw new IllegalStateException("no tree");
    }

    void look(double x, double y, double z) { cmd("execute as @a at @s anchored eyes run tp @s ~ ~ ~ facing " + x + " " + y + " " + z); ctx.waitTicks(5); }
    /** Stands on two corners and looks down, like a player would. */
    void area(int x0, int z0, int x1, int z1) {
        for (int[] c : new int[][]{{x0, z0}, {x1, z1}}) { cmd("tp @a " + (c[0] + 0.5) + " " + gy + " " + (c[1] + 0.5) + " 0 90"); ctx.waitTicks(8); ctx.getInput().pressKey(InputConstants.KEY_NUMPAD7); ctx.waitTicks(3); }
        pic("area"); cmd("tp @a 0.5 " + gy + " 0.5 0 0"); ctx.waitTicks(5);
    }
    void mark(int x, int z) { area(x - 5, z - 4, x + 6, z + 6); }
    void start() { ctx.getInput().pressKey(InputConstants.KEY_NUMPAD8); ctx.waitTicks(3); check("running", ctx.computeOnClient(mc -> WoodFarm.BOT.running())); }
    int logs(int x, int z) { return ctx.computeOnClient(mc -> { int n = 0; for (BlockPos p : BlockPos.betweenClosed(x, gy, z, x + 1, gy + 45, z + 1)) if (mc.level.getBlockState(p).is(Blocks.SPRUCE_LOG)) n++; return n; }); }

    int saplings(int x, int z) { return ctx.computeOnClient(mc -> { int n = 0; for (BlockPos p : BlockPos.betweenClosed(x, gy, z, x + 1, gy, z + 1)) if (mc.level.getBlockState(p).is(Blocks.SPRUCE_SAPLING)) n++; return n; }); }

    /** Plain axe, no saplings: they have to come from the leaves. */
    void fell() {
        tree(0, 8); mark(0, 8); pic("marked");
        System.out.println("INFO logs " + logs(0, 8)); dump("placed"); start(); ctx.waitTicks(500); pic("climbing");
        if (!until("felled", 3000, mc -> WoodFarm.BOT.felled() >= 1)) return;
        pic("felled"); dump("felled"); check("no log left", logs(0, 8) == 0);
        cmd("gamerule minecraft:random_tick_speed 40");
        until("four saplings gathered", 2400, mc -> mc.player.getInventory().countItem(net.minecraft.world.item.Items.SPRUCE_SAPLING) >= 4);
        cmd("gamerule minecraft:random_tick_speed 0");
        until("planted", 1200, mc -> WoodFarm.BOT.planted() >= 1); pic("planted");
        check("2x2 saplings " + saplings(0, 8), saplings(0, 8) == 4);
        check("unhurt " + status(), ctx.computeOnClient(mc -> mc.player.getHealth() >= 19));
    }

    /** Two trees, grown again and felled again. */
    void regrow() {
        tree(0, 8); tree(9, 6); area(-4, 3, 14, 14); start();
        until("both felled", 3600, mc -> WoodFarm.BOT.felled() >= 2);
        until("both planted", 1500, mc -> WoodFarm.BOT.planted() >= 2); pic("both");
        cmd("gamerule minecraft:random_tick_speed 60");
        until("regrown and felled again", 4000, mc -> WoodFarm.BOT.felled() >= 3); pic("again");
        cmd("gamerule minecraft:random_tick_speed 20");
        until("planted again", 2500, mc -> WoodFarm.BOT.planted() >= 3);
        check("healthy " + status(), ctx.computeOnClient(mc -> mc.player.getHealth() >= 18));
    }

    /** Small spruces, a log cabin and free ground in the same area. */
    void dump(String when) {
        for (int i = 0; i < 2; i++) {
            java.util.function.Function<net.minecraft.world.level.Level, String> f = l -> { StringBuilder b = new StringBuilder(); for (BlockPos p : BlockPos.betweenClosed(-6, gy - 1, 1, 10, gy + 40, 16)) if (l.getBlockState(p).is(net.minecraft.tags.BlockTags.LOGS)) b.append(p.getX()).append(',').append(p.getY() - gy).append(',').append(p.getZ()).append(' '); return b.toString(); };
            System.out.println("DUMP " + when + (i == 0 ? " client " + ctx.computeOnClient(mc -> f.apply(mc.level)) : " server " + server.computeOnServer(x -> f.apply(x.overworld()))));
        }
    }

    void small() {
        cmd("place feature minecraft:spruce 2 " + gy + " 7", "place feature minecraft:pine 7 " + gy + " 9",
            "fill 12 " + gy + " 5 16 " + (gy + 5) + " 9 spruce_log hollow", "fill 11 " + (gy + 6) + " 4 17 " + (gy + 6) + " 10 spruce_leaves[persistent=true]");
        ctx.waitTicks(10); dump("placed");
        // something nice out of reach: not worth building a tower for
        cmd("setblock -3 " + (gy + 3) + " 12 oak_leaves[persistent=true]", "summon item -2.5 " + (gy + 4.1) + " 12.5 {Item:{id:\"minecraft:spruce_log\",count:1},Motion:[0.0,0.0,0.0]}"); ctx.waitTicks(10);
        int cabin = server.computeOnServer(l -> { int n = 0; for (BlockPos p : BlockPos.betweenClosed(12, gy, 5, 16, gy + 6, 9)) if (!l.overworld().getBlockState(p).isAir()) n++; return n; });
        area(-6, 3, 18, 14); start();
        until("one felled", 1200, mc -> WoodFarm.BOT.felled() >= 1); dump("one"); until("small ones felled", 2400, mc -> WoodFarm.BOT.felled() >= 2); dump("two"); pic("small");
        until("new 2x2 places planted", 1500, mc -> WoodFarm.BOT.planted() >= 2); pic("newplaces");
        int after = server.computeOnServer(l -> { int n = 0; for (BlockPos p : BlockPos.betweenClosed(12, gy, 5, 16, gy + 6, 9)) if (!l.overworld().getBlockState(p).isAir()) n++; return n; });
        check("cabin untouched " + cabin + " " + after, cabin == after);
        dump("end");
        int stray = server.computeOnServer(l -> { int n = 0; for (BlockPos p : BlockPos.betweenClosed(-8, gy, 1, 11, gy + 20, 16)) if (l.overworld().getBlockState(p).is(Blocks.SPRUCE_LOG)) n++; return n; });
        check("no logs left standing about " + stray, stray == 0);
        check("trunks gone", ctx.computeOnClient(mc -> !mc.level.getBlockState(new BlockPos(2, gy + 1, 7)).is(Blocks.SPRUCE_LOG) && !mc.level.getBlockState(new BlockPos(7, gy + 1, 9)).is(Blocks.SPRUCE_LOG)));
    }

    /** A tree somebody left half cut: the lower part has holes, so there is no staircase. */
    void broken() {
        tree(0, 8); area(-5, 4, 6, 14);
        cmd("fill 0 " + (gy + 1) + " 8 1 " + (gy + 4) + " 9 air", "setblock 0 " + (gy + 7) + " 9 air", "setblock 1 " + (gy + 9) + " 8 air"); ctx.waitTicks(5);
        cmd("give @a spruce_log 16"); System.out.println("INFO logs " + logs(0, 8)); start();
        until("broken tree felled", 3500, mc -> WoodFarm.BOT.felled() >= 1); pic("broken");
        check("nothing left " + logs(0, 8), logs(0, 8) == 0);
        check("unhurt " + status(), ctx.computeOnClient(mc -> mc.player.getHealth() >= 18));
    }

    /** Every way in which the farm ends by itself must leave the game running. */
    void stops() {
        tree(0, 8); area(-5, 4, 6, 14);
        cmd("setblock -6 " + gy + " 2 chest"); for (int i = 0; i < 27; i++) cmd("item replace block -6 " + gy + " 2 container." + i + " with cobblestone 64");
        for (int i = 0; i < 31; i++) cmd("give @a spruce_log 64"); ctx.waitTicks(10);
        press(); ctx.waitTicks(40); stopped("Inventory full");
        look(-5.5, gy + 0.5, 2.5); ctx.getInput().pressKey(InputConstants.KEY_NUMPAD7); ctx.waitTicks(3);
        press(); ctx.waitTicks(200); stopped("The chest is full");
        cmd("clear @a spruce_log", "setblock -6 " + gy + " 2 air", "give @a spruce_log 1984"); ctx.waitTicks(10);
        press(); ctx.waitTicks(40); stopped("The chest is gone");
        cmd("clear @a", "give @a bread 5", "give @a diamond_axe[damage=1555]"); ctx.waitTicks(10);
        press(); ctx.waitTicks(40); stopped("No axe");
        cmd("clear @a", "give @a diamond_axe", "effect give @a hunger 14 160 true"); ctx.waitTicks(300);
        press(); ctx.waitTicks(20); stopped("Hungry");
    }
    void press() { ctx.getInput().pressKey(InputConstants.KEY_NUMPAD8); }
    void stopped(String why) { String st = status(); check("ends quietly: " + why + " | " + st, st.contains(why) && ctx.computeOnClient(mc -> !WoodFarm.BOT.running() && mc.player.input instanceof net.minecraft.client.player.KeyboardInput)); }

    /** Trunks that touch, double chests with every slot reserved for logs, a bed in the open. */
    void setup(boolean film) {
        cmd("time set " + (film ? 1000 : 6000));
        tree(0, 9); tree(2, 10); if (film) tree(-7, 13);
        for (int y = 0; y < 2; y++) cmd("setblock -5 " + (gy + y) + " 2 chest[facing=south,type=right]", "setblock -4 " + (gy + y) + " 2 chest[facing=south,type=left]");
        for (int i = 0; i < 27; i++) cmd("item replace block -5 " + gy + " 2 container." + i + " with spruce_log 1", "item replace block -4 " + gy + " 2 container." + i + " with spruce_log 1");
        cmd("setblock -3 " + gy + " 2 crafting_table", "setblock -1 " + gy + " 2 white_bed[part=foot,facing=east]", "setblock 0 " + gy + " 2 white_bed[part=head,facing=east]",
            "clear @a", "give @a diamond_sword", "give @a diamond_pickaxe", "give @a diamond_axe[enchantments={efficiency:5}]", "give @a golden_carrot 63", "give @a stick 3", "give @a diamond 10");
        for (int i = 0; i < 25; i++) cmd("give @a cobblestone 64");
        for (String a : new String[]{"head diamond_helmet", "chest diamond_chestplate", "legs diamond_leggings", "feet diamond_boots"}) cmd("item replace entity @a armor." + a.split(" ")[0] + " with " + a.split(" ")[1]);
        area(-9, 6, 9, 18);
        cmd("tp @a -2.5 " + gy + " 5.5"); ctx.waitTicks(5); look(-3.9, gy + 0.5, 2.9); ctx.getInput().pressKey(InputConstants.KEY_NUMPAD7); ctx.waitTicks(3);
        int trees = film ? 3 : 2;
        check("trees found " + ctx.computeOnClient(mc -> places()), ctx.computeOnClient(mc -> places()) == trees);
        cmd("gamerule minecraft:random_tick_speed 30", "gamerule minecraft:advance_time true");
        start();
        if (film) {
            Vec3 aim = null; int n = 0, slept = 0;
            ctx.waitTicks(110); // the outline of the area fades
            for (int t = 0; t < 5600 && slept < 14; t += 5) {
                String st = ctx.computeOnClient(mc -> WoodFarm.BOT.status());
                Vec3 me = ctx.computeOnClient(mc -> mc.player.position());
                if (WoodFarm.BOT.planted() >= 3 && slept == 0 && !st.contains("bed") && !st.contains("sleep")) cmd("time set 12800");
                if (st.contains("sleep")) slept++;
                boolean home = st.contains("chest") || st.contains("bed") || st.contains("sleep");
                Vec3 want = me.add(0, 1.2, 0); boolean cut = home != Film.from.equals(new Vec3(3, gy + 4.5, 8)) || aim == null;
                aim = cut ? want : aim.add(want.subtract(aim).scale(0.12));
                Vec3 to = aim, from = home ? new Vec3(3, gy + 4.5, 8) : new Vec3(14, gy + 9, -9);
                String name = String.format("f%05d", n++);
                System.out.println("FRAME " + name + " " + st);
                ctx.runOnClient(mc -> { Film.from = from; Film.to = to; Film.on = true; mc.gui.toastManager().clear(); mc.gui.hud.toggle(); mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK); });
                ctx.takeScreenshot(TestScreenshotOptions.of("out-" + name).disableCounterPrefix());
                ctx.runOnClient(mc -> { Film.on = false; mc.gui.hud.toggle(); mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON); });
                ctx.takeScreenshot(TestScreenshotOptions.of("eye-" + name).disableCounterPrefix());
                ctx.waitTicks(5);
            }
        }
        until("touching trees felled", 3600, mc -> WoodFarm.BOT.felled() >= trees);
        check("no trunk left " + logs(0, 9) + " " + logs(2, 10), logs(0, 9) + logs(2, 10) == 0);
        until("both replanted", 1500, mc -> WoodFarm.BOT.planted() >= trees);
        check("2x2 each " + saplings(0, 9) + " " + saplings(2, 10), saplings(0, 9) == 4 && saplings(2, 10) == 4);
        int inChest = server.computeOnServer(s -> { int c = 0; for (int x = -5; x <= -4; x++) c += ((net.minecraft.world.level.block.entity.ChestBlockEntity) s.overworld().getBlockEntity(new BlockPos(x, gy, 2))).countItem(net.minecraft.world.item.Items.SPRUCE_LOG); return c; });
        check("logs in the reserved chest " + inChest, inChest > 54 + 32);
        if (!film) { cmd("time set 12800"); until("asleep in the bed outside", 1500, mc -> mc.player.isSleeping()); }
        check("healthy " + status(), ctx.computeOnClient(mc -> mc.player.getHealth() >= 18));
    }
    static int places() { return WoodFarm.BOT.places(); }

    void night() {
        tree(0, 8); mark(0, 8);
        // a house with a door in the south wall, the bed inside
        cmd("fill -20 " + gy + " -12 -14 " + (gy + 3) + " -6 oak_planks hollow", "setblock -17 " + gy + " -6 oak_door[half=lower,facing=south]", "setblock -17 " + (gy + 1) + " -6 oak_door[half=upper,facing=south]",
            "fill -19 " + gy + " -11 -15 " + (gy + 2) + " -7 air", "setblock -18 " + gy + " -10 red_bed[part=foot,facing=north]", "setblock -18 " + gy + " -11 red_bed[part=head,facing=north]");
        start(); ctx.waitTicks(300);
        cmd("time set 13000", "gamerule minecraft:advance_time true");
        until("tree finished before bed", 5000, mc -> WoodFarm.BOT.felled() >= 1);
        until("asleep", 3000, mc -> mc.player.isSleeping()); pic("asleep");
        check("door shut", ctx.computeOnClient(mc -> !mc.level.getBlockState(new BlockPos(-17, gy, -6)).getValue(DoorBlock.OPEN)));
        until("awake", 1000, mc -> !mc.player.isSleeping());
        until("back at work outside", 2500, mc -> WoodFarm.BOT.running() && mc.player.getZ() > -5); pic("back");
    }

    void chest() {
        cmd("setblock -6 " + gy + " 4 chest"); tree(0, 8); mark(0, 8);
        look(-5.5, gy + 0.5, 4.5); pic("chest"); ctx.getInput().pressKey(InputConstants.KEY_NUMPAD7); ctx.waitTicks(3);
        for (int i = 0; i < 24; i++) cmd("give @a spruce_log 64");
        for (int i = 0; i < 5; i++) cmd("give @a cobblestone 64");
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> System.out.println("INFO free " + mc.player.getInventory().getFreeSlot()));
        // hungry as well
        cmd("effect give @a hunger 12 120 true"); ctx.waitTicks(260);
        System.out.println("INFO food " + ctx.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel()));
        start();
        until("logs unloaded", 1500, mc -> mc.player.getInventory().countItem(net.minecraft.world.item.Items.SPRUCE_LOG) <= 64);
        check("chest holds the logs", server.computeOnServer(s -> { var be = (net.minecraft.world.level.block.entity.ChestBlockEntity) s.overworld().getBlockEntity(new BlockPos(-6, gy, 4)); return be.countItem(net.minecraft.world.item.Items.SPRUCE_LOG) == 23 * 64; }));
        until("goes on felling", 5000, mc -> WoodFarm.BOT.felled() >= 1);
        check("ate " + ctx.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel()), ctx.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel() >= 15));
    }

    void hole() {
        tree(0, 8); mark(0, 8);
        cmd("fill -8 " + gy + " -8 4 " + (gy + 4) + " 4 stone", "fill -2 " + gy + " -2 -2 " + (gy + 4) + " -2 air", "give @a dirt 16", "tp @a -1.5 " + gy + " -1.5"); ctx.waitTicks(20); pic("in the hole");
        start();
        until("out of a hole 5 deep and felled", 6000, mc -> WoodFarm.BOT.felled() >= 1);
    }

    /** Knocked off the staircase half way. */
    void fall() {
        tree(9, 6); mark(9, 6); start(); ctx.waitTicks(20);
        ctx.runOnClient(mc -> { if (WoodFarm.BOT.running()) mc.options.keyUp.setDown(true); }); ctx.waitTicks(3); ctx.runOnClient(mc -> mc.options.keyUp.setDown(false));
        check("stops when the player walks", ctx.computeOnClient(mc -> !WoodFarm.BOT.running()));
        start();
        until("half way up", 3000, mc -> mc.player.getY() > gy + 7);
        cmd("effect give @a slow_falling 10", "tp @a 5.5 " + (gy + 3) + " 6.5");
        until("felled after falling off", 4000, mc -> WoodFarm.BOT.felled() >= 1);
        check("nothing left " + logs(9, 6), logs(9, 6) == 0);
    }

    void danger() {
        tree(0, 8); mark(0, 8); for (String a : new String[]{"head diamond_helmet", "chest diamond_chestplate", "legs diamond_leggings", "feet diamond_boots"}) cmd("item replace entity @a armor." + a.split(" ")[0] + " with " + a.split(" ")[1]);
        // leaving a world with a built in server would wait for a server thread that the test tool holds
        StringBuilder left = new StringBuilder(); ctx.runOnClient(mc -> WoodFarm.BOT.exit = (m, text) -> left.append(text.getString()));
        start(); ctx.waitTicks(100);
        cmd("time set midnight", "execute at @a run summon zombie ~4 ~ ~", "execute at @a run summon zombie ~ ~ ~-5", "execute at @a run summon spider ~-5 ~ ~");
        until("monsters are there", 100, mc -> { for (var e : mc.level.entitiesForRendering()) if (e instanceof net.minecraft.world.entity.monster.Enemy) return true; return false; });
        until("monsters beaten", 4000, mc -> { for (var e : mc.level.entitiesForRendering()) if (e instanceof net.minecraft.world.entity.monster.Enemy) return false; return true; });
        System.out.println("INFO " + status()); check("still running", ctx.computeOnClient(mc -> WoodFarm.BOT.running()));
        cmd("damage @p 13 minecraft:generic_kill");
        for (int i = 0; i < 40 && ctx.computeOnClient(mc -> mc.level != null && WoodFarm.BOT.running()); i++) ctx.waitTicks(1);
        check("left the world on low health", ctx.computeOnClient(mc -> !WoodFarm.BOT.running()));
        check("asked to disconnect: " + left, !left.isEmpty());
    }
}
