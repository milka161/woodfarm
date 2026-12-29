package woodfarm;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Decides what to do next: stay alive, sleep, unload, plant, collect, fell, wait. */
public final class Bot {
    static final Logger LOG = LoggerFactory.getLogger("woodfarm");
    /** Below this much life the bot leaves the server. */
    private static final float LEAVE_AT = 10;

    private enum Job { NONE, FELL, PLANT, COLLECT, UNLOAD, SLEEP, AWAY, EAT, WALK }

    private Minecraft mc;
    private LocalPlayer body;
    private ClientInput keyboard;
    private Walker w;
    private Job job = Job.NONE;
    private Feller feller;
    private BlockPos target;
    private ItemEntity item;
    private int ticks, wait, jobTicks, showMarks, misses, felled, planted;
    /** Things that did not work and when to try again. */
    private final Map<Object, Integer> later = new HashMap<>();
    String status = "off";

    public boolean running() { return body != null; }
    public int felled() { return felled; }
    public int planted() { return planted; }
    public String status() { return status; }
    public int places() { Minecraft now = Minecraft.getInstance(); return Places.here(now).trees.size(); }

    // ---- marking

    void mark(Minecraft mc) {
        Places here = Places.here(mc);
        showMarks = 100;
        BlockPos p = seen(mc);
        if (p == null) { say(mc, "Look at a corner of the area or at a chest."); return; }
        BlockState s = mc.level.getBlockState(p);
        if (s.getBlock() instanceof ChestBlock || s.getBlock() instanceof BarrelBlock) {
            boolean same = here.chest != null && Places.pos(here.chest).equals(p);
            here.chest = same ? null : Places.array(p); Places.save();
            LOG.info("chest {} {}", p, same ? "forgotten" : "set");
            say(mc, same ? "Chest forgotten." : "Chest set, the logs go in here.");
            return;
        }
        if (corner == null || corner.distSqr(p) > 200 * 200) { corner = p; say(mc, "Corner 1 set. Now look at the opposite corner and press the key again."); return; }
        int w = Math.abs(corner.getX() - p.getX()) + 1, l = Math.abs(corner.getZ() - p.getZ()) + 1;
        if (w < 4 || l < 4 || w > Area.MAX || l > Area.MAX) { corner = null; say(mc, "The area is " + w + " x " + l + ", allowed are 4 to " + Area.MAX + ". Please mark it again."); return; }
        here.area = new int[]{corner.getX(), corner.getY(), corner.getZ(), p.getX(), p.getY(), p.getZ()}; here.trees.clear(); corner = null;
        Area area = new Area(mc, here.area); area.scan(here.trees); Places.save();
        LOG.info("area {} x {}, {} big, {} small", w, l, here.trees.size(), area.singles.size());
        say(mc, "Area " + w + " x " + l + " marked: " + here.trees.size() + " big and " + area.singles.size() + " small spruces.");
    }

    private BlockPos corner;
    private Area area;
    private int looked;

    /** The block in view, low hanging leaves are looked through. */
    private static BlockPos seen(Minecraft mc) {
        Vec3 eye = mc.player.getEyePosition(), dir = mc.player.getViewVector(1);
        for (double d = 0; d < 64; d += 0.05) {
            BlockPos p = BlockPos.containing(eye.add(dir.scale(d))); BlockState s = mc.level.getBlockState(p);
            if (s.is(Blocks.SPRUCE_SAPLING) || !s.is(BlockTags.LEAVES) && !s.getCollisionShape(mc.level, p).isEmpty()) return p;
        }
        return null;
    }

    static void say(Minecraft mc, String s) { mc.player.sendOverlayMessage(Component.literal(s)); }

    // ---- start and stop

    void start(Minecraft mc) {
        if (running()) return;
        if (Places.here(mc).area == null) { say(mc, "Mark the area first: one corner, then the opposite one."); return; }
        area = new Area(mc, Places.here(mc).area); looked = 0;
        if (area.distance(mc.player.blockPosition()) > 48) { say(mc, "Too far away from the marked area."); return; }
        this.mc = mc; body = mc.player; keyboard = body.input; w = new Walker(mc); body.input = w.steer;
        w.steer.yaw = body.getYRot();
        w.avoid = p -> { for (BlockPos t : trees(mc)) if (p.getX() - t.getX() >= 0 && p.getX() - t.getX() <= 1 && p.getZ() - t.getZ() >= 0 && p.getZ() - t.getZ() <= 1) return true; return false; };
        later.clear(); ticks = misses = 0; feller = null; free();
        say(mc, "Wood Farm is running.");
        LOG.info("started at {}", body.blockPosition());
    }

    void stop(String why) {
        if (!running()) return;
        LOG.info("stopped: {}", why);
        status = "off: " + why;
        if (body.input == w.steer) body.input = keyboard;
        mc.options.keyUse.setDown(false);
        if (mc.gameMode != null) mc.gameMode.stopDestroyBlock();
        if (body.containerMenu != body.inventoryMenu) body.closeContainer();
        if (mc.level != null) mc.level.playLocalSound(body, SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.PLAYERS, 1, 0.8f);
        body.sendSystemMessage(Component.literal("[Wood Farm] " + why));
        body = null; feller = null; job = Job.NONE;
    }

    void lost() { if (running()) { status = "off: disconnected"; body = null; feller = null; job = Job.NONE; mc.options.keyUse.setDown(false); } }

    /** For Remote: walk somewhere, then carry on. */
    void walk(BlockPos to) { if (running()) { free(); target = to; job = Job.WALK; } }

    private List<BlockPos> trees(Minecraft mc) {
        List<BlockPos> l = new ArrayList<>();
        for (int[] t : Places.here(mc).trees) { BlockPos p = Places.pos(t); if (p.distSqr(mc.player.blockPosition()) < 80 * 80 && mc.level.hasChunk(p.getX() >> 4, p.getZ() >> 4)) l.add(p); }
        return l;
    }

    private void free() { job = Job.NONE; target = null; item = null; jobTicks = 0; if (w != null) { w.forget(); w.fill = Hands.SCAFFOLD; w.build = true; } }
    private void postpone(Object what, int seconds) { later.put(what, ticks + seconds * 20); }
    private boolean ready(Object what) { return later.getOrDefault(what, 0) <= ticks; }

    private void outline(Minecraft now) {
        int[] a = Places.here(now).area;
        if (corner != null) for (int i = 0; i < 4; i++) now.level.addParticle(ParticleTypes.HAPPY_VILLAGER, corner.getX() + 0.5, corner.getY() + 1 + i * 0.5, corner.getZ() + 0.5, 0, 0, 0);
        if (a == null || corner != null) return;
        double y = Math.max(a[1], a[4]) + 1.3; int x0 = Math.min(a[0], a[3]), x1 = Math.max(a[0], a[3]) + 1, z0 = Math.min(a[2], a[5]), z1 = Math.max(a[2], a[5]) + 1;
        for (int x = x0; x <= x1; x++) for (int z : new int[]{z0, z1}) now.level.addParticle(ParticleTypes.HAPPY_VILLAGER, x, y, z, 0, 0, 0);
        for (int z = z0; z <= z1; z++) for (int x : new int[]{x0, x1}) now.level.addParticle(ParticleTypes.HAPPY_VILLAGER, x, y, z, 0, 0, 0);
    }

    // ---- every tick

    private boolean leave;
    /** How to leave the server; the game test swaps it. */
    public java.util.function.BiConsumer<Minecraft, Component> exit = Minecraft::disconnectFromWorld;

    /** Same way out as the button in the pause menu, once the running tick is over. */
    void afterTick(Minecraft now) {
        if (!leave) return;
        leave = false;
        if (now.level != null) exit.accept(now, Component.literal("Wood Farm: low health, disconnected to keep you alive."));
    }

    void tick(Minecraft now) {
        if (showMarks > 0 && --showMarks % 8 == 0) outline(now);
        if (!running()) return;
        ticks++;
        if (now.player != body || body.isDeadOrDying()) { stop("You died."); return; }
        if (now.gui.screen() == null && (mc.options.keyUp.isDown() || mc.options.keyDown.isDown() || mc.options.keyLeft.isDown() || mc.options.keyRight.isDown())) { stop("You took over."); return; }
        if (body.getHealth() <= LEAVE_AT && !body.getAbilities().invulnerable) {
            LOG.warn("only {} health left at {}, leaving", body.getHealth(), body.blockPosition());
            stop("Low health.");
            leave = true;
            return;
        }
        w.begin();
        if (body.isSleeping()) { status = "sleeping"; w.end(); return; }
        if (!defend()) work();
        if (!running()) return; // stopped itself
        if (body.isInWater()) w.steer.jump = true;
        w.end();
        if (ticks % 20 == 0) say(mc, "Wood Farm: " + status);
    }

    /** Hits monsters that come close. Never players, never neutral mobs. */
    private boolean defend() {
        LivingEntity foe = null; double near = 3.0;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity l) || !(e instanceof Enemy) || e instanceof NeutralMob || !l.isAlive()) continue;
            double d = e.getBoundingBox().distanceToSqr(body.getEyePosition());
            if (d < near * near && body.hasLineOfSight(e)) { near = Math.sqrt(d); foe = l; }
        }
        if (foe == null) return false;
        status = "fighting";
        mc.options.keyUse.setDown(false);
        if (body.containerMenu != body.inventoryMenu) body.closeContainer();
        Hands.hold(mc, Hands.SWORD);
        boolean seen = w.look(foe.getBoundingBox().getCenter());
        if (seen && body.getAttackStrengthScale(0.5f) >= 0.95f) { mc.gameMode.attack(body, foe); body.swing(InteractionHand.MAIN_HAND); }
        if (feller != null && feller.up()) w.moveTo(Math.floor(body.getX()) + 0.5, Math.floor(body.getZ()) + 0.5);
        return true;
    }

    private void work() {
        jobTicks++;
        switch (job) {
            case NONE -> { if (wait > 0) { wait--; return; } next(); }
            case FELL -> fell();
            case PLANT -> plant();
            case COLLECT -> collect();
            case UNLOAD -> unload();
            case SLEEP -> sleep();
            case AWAY -> { status = "waiting for the trees to grow"; if (w.go(this::clearOfTrees, null) != Walker.Result.GOING) free(); }
            case EAT -> eat();
            case WALK -> { status = "walking to " + target.toShortString(); Walker.Result r = w.go(target::equals, target); if (r != Walker.Result.GOING) { if (r == Walker.Result.FAILED) LOG.info("no way to {}", target); free(); } }
        }
    }

    private void set(Job j, BlockPos t) { free(); job = j; target = t; }

    private void next() {
        int food = body.getFoodData().getFoodLevel();
        boolean hasFood = Hands.count(mc, Hands.FOOD) > 0;
        if ((food <= 14 || food < 20 && body.getHealth() < 16) && hasFood) { set(Job.EAT, null); return; }
        if (food <= 6) { stop("Hungry and nothing left to eat."); return; }
        long day = Math.floorMod(mc.level.getOverworldClockTime(), 24000L);
        if (day >= 12560 && day < 23450 && ready("bed")) {
            BlockPos bed = bed();
            if (bed != null) { set(Job.SLEEP, bed); return; }
            postpone("bed", 60); body.sendSystemMessage(Component.literal("[Wood Farm] No free bed within 48 blocks."));
        }
        if (area.distance(body.blockPosition()) > 80) { stop("Too far away from the area."); return; }
        Places here = Places.here(mc);
        if (looked == 0 || ticks - looked >= 100) { looked = ticks; if (area.scan(here.trees)) Places.save(); }
        List<BlockPos> trees = trees(mc);
        int saplings = Hands.count(mc, Hands.SAPLING);
        if (Hands.free(mc) < 3) {
            if (here.chest != null && Hands.count(mc, Hands.LOG) > 64) { set(Job.UNLOAD, Places.pos(here.chest)); return; }
            stop("Inventory full."); return;
        }
        for (BlockPos t : near(trees)) if (ready(t) && Feller.top(mc, t) < t.getY()) { int m = missing(t); if (m > 0 && saplings >= m) { set(Job.PLANT, t); return; } }
        item = drop();
        if (item != null) { ItemEntity i = item; set(Job.COLLECT, i.blockPosition()); item = i; w.build = false; return; }
        boolean ripe = false;
        for (BlockPos t : near(trees)) if (Feller.top(mc, t) >= t.getY()) {
            ripe = true;
            if (!ready(t)) continue;
            if (Hands.count(mc, Hands.AXE) == 0) { stop("No axe left that would last."); return; }
            set(Job.FELL, t); feller = new Feller(mc, w, t, 4); return;
        }
        for (BlockPos t : near(area.singles)) if (ready(t) && Feller.top(mc, t, 1) >= t.getY()) {
            ripe = true;
            if (Hands.count(mc, Hands.AXE) == 0) { stop("No axe left that would last."); return; }
            set(Job.FELL, t); feller = new Feller(mc, w, t, 1); return;
        }
        // spare saplings open up new places
        if (saplings >= 4 && trees.stream().noneMatch(t -> Feller.top(mc, t) < t.getY() && missing(t) > 0) && ready("room")) {
            BlockPos spot = area.room(here.trees);
            if (spot == null) postpone("room", 30); else { here.trees.add(Places.array(spot)); Places.save(); LOG.info("new place {}", spot); return; }
        }
        if (ripe && ++misses > 60) { stop("Stuck."); return; }
        // bone meal is only used from the hotbar
        for (BlockPos t : near(trees)) if (ready(t) && missing(t) == 0 && boneMeal()) { set(Job.PLANT, t); return; }
        // nothing to do: a good moment to bring the logs home
        if (here.chest != null && Hands.count(mc, Hands.LOG) > 128 && ready("unload")) { postpone("unload", 120); set(Job.UNLOAD, Places.pos(here.chest)); return; }
        if (!clearOfTrees(w.feet()) && ready("away")) { postpone("away", 20); set(Job.AWAY, null); return; }
        status = trees.stream().anyMatch(t -> Feller.top(mc, t) < t.getY() && missing(t) > 0) ? "waiting for saplings from the leaves" : "waiting for the trees to grow";
        wait = 20;
    }

    private boolean boneMeal() { for (int i = 0; i < 9; i++) if (Hands.BONE_MEAL.test(body.getInventory().getItem(i))) return true; return false; }
    private List<BlockPos> near(List<BlockPos> l) { l.sort(Comparator.comparingDouble(p -> p.distSqr(body.blockPosition()))); return l; }
    private boolean clearOfTrees(BlockPos p) { for (BlockPos t : trees(mc)) if (p.getX() > t.getX() - 3 && p.getX() < t.getX() + 4 && p.getZ() > t.getZ() - 3 && p.getZ() < t.getZ() + 4) return false; return true; }
    private int missing(BlockPos t) { int n = 0; for (int[] c : Feller.RING) if (!mc.level.getBlockState(t.offset(c[0], 0, c[1])).is(Blocks.SPRUCE_SAPLING)) n++; return n; }

    private void fell() {
        status = "felling: " + feller.status();
        if (jobTicks > 20 * 600) { giveUp("Takes too long."); return; }
        if (feller.lost()) { LOG.info("fell off the staircase at {}", body.position()); BlockPos t = feller.base; int size = feller.size(); set(Job.FELL, t); feller = new Feller(mc, w, t, size); if (++misses > 12) giveUp("Keeps falling off."); return; }
        switch (feller.tick()) {
            case WORKING -> { if (Hands.count(mc, Hands.AXE) == 0) stop("No axe left that would last."); }
            case FAILED -> giveUp(feller.why);
            case DONE -> { felled++; misses = 0; LOG.info("felled {}", feller.base); feller = null; free(); wait = 10; }
        }
    }

    private void giveUp(String why) {
        LOG.warn("gave up on tree {} from {}: {}", feller.base, body.position(), why);
        body.sendSystemMessage(Component.literal("[Wood Farm] Tree at " + feller.base.toShortString() + ": " + why + " Next try in 1 minute."));
        postpone(feller.base, 60); feller = null; misses = 0; free();
    }

    private void plant() {
        status = "planting";
        BlockPos t = target;
        Predicate<BlockPos> beside = p -> { int x = p.getX() - t.getX(), z = p.getZ() - t.getZ(); return Math.abs(p.getY() - t.getY()) <= 1 && x >= -1 && x <= 2 && z >= -1 && z <= 2 && (x < 0 || x > 1 || z < 0 || z > 1); };
        if (jobTicks > 1200) { postpone(t, 60); free(); return; }
        if (!beside.test(w.feet()) || !body.onGround()) { if (w.go(beside, t) == Walker.Result.FAILED) { postpone(t, 60); free(); } return; }
        if (jobTicks % 5 != 0) return;
        if (Feller.top(mc, t) >= t.getY()) { free(); return; }
        for (int[] c : Feller.RING) {
            BlockPos p = t.offset(c[0], 0, c[1]);
            if (mc.level.getBlockState(p).is(Blocks.SPRUCE_SAPLING)) continue;
            if (!Hands.hold(mc, Hands.SAPLING)) { free(); return; }
            w.place(p.below(), Direction.UP);
            if (!mc.level.getBlockState(p).is(Blocks.SPRUCE_SAPLING) && jobTicks > 400) { postpone(t, 60); body.sendSystemMessage(Component.literal("[Wood Farm] Nothing can be planted at " + p.toShortString() + ".")); free(); }
            return;
        }
        if (boneMeal() && Hands.hold(mc, Hands.BONE_MEAL)) { w.use(t); return; }
        planted++; LOG.info("planted {}", t); free();
    }

    private ItemEntity drop() {
        ItemEntity best = null; double d = 1e9;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof ItemEntity i) || !i.onGround() || !ready(i.getId())) continue;
            ItemStack s = i.getItem();
            if (!Hands.LOG.or(Hands.SAPLING).test(s) || i.isInWater()) continue;
            BlockPos p = i.blockPosition();
            if (area.distance(p) > 8 || p.getY() < area.y0 - 3 || p.getY() > area.y1) continue;
            double x = i.distanceToSqr(body);
            if (x < d) { d = x; best = i; }
        }
        return best;
    }

    private void collect() {
        status = "collecting";
        if (!item.isAlive() || jobTicks > 400) { if (item.isAlive()) postpone(item.getId(), 60); free(); return; }
        BlockPos p = BlockPos.containing(item.getX(), item.getY() + 0.3, item.getZ());
        if (!p.equals(target)) { target = p; w.forget(); }
        Walker.Result r = w.go(q -> Math.abs(q.getY() - p.getY()) <= 1 && Math.abs(q.getX() - p.getX()) + Math.abs(q.getZ() - p.getZ()) <= 1, p);
        if (r == Walker.Result.FAILED || r == Walker.Result.THERE && jobTicks > 100) { postpone(item.getId(), 45); free(); }
        else if (r == Walker.Result.THERE && w.stand(p) >= 0) w.moveTo(item.getX(), item.getZ());
    }

    /** Chest slots may be reserved for logs, so whatever does not fit is left alone. */
    private final java.util.Set<Integer> refused = new java.util.HashSet<>();

    private void unload() {
        status = "bringing the logs to the chest";
        if (jobTicks > 1600) { stop("The chest cannot be opened."); return; }
        if (body.containerMenu == body.inventoryMenu) {
            refused.clear();
            BlockPos c = target;
            if (!(mc.level.getBlockState(c).getBlock() instanceof ChestBlock || mc.level.getBlockState(c).getBlock() instanceof BarrelBlock)) { stop("The chest is gone."); return; }
            Predicate<BlockPos> by = p -> p.getY() <= c.getY() + 1 && p.getY() >= c.getY() - 2 && p.distSqr(c) <= 6;
            Walker.Result r = by.test(w.feet()) ? Walker.Result.THERE : w.go(by, c);
            if (r == Walker.Result.FAILED) { stop("No way to the chest."); return; }
            if (r == Walker.Result.THERE && jobTicks % 20 == 0) w.use(c);
            return;
        }
        if (jobTicks % 4 != 0) return;
        int saplings = 0; boolean kept = false;
        for (Slot s : body.containerMenu.slots) {
            if (s.container != body.getInventory()) continue;
            ItemStack st = s.getItem();
            // one stack of logs stays with the player, to build out of holes with
            if (Hands.LOG.test(st) && !kept) { kept = true; continue; }
            boolean spare = Hands.SAPLING.test(st) && (saplings += st.getCount()) > 64;
            if (!Hands.LOG.test(st) && !st.is(Items.STICK) && !spare || refused.contains(s.index)) continue;
            int before = st.getCount();
            mc.gameMode.handleContainerInput(body.containerMenu.containerId, s.index, 0, ContainerInput.QUICK_MOVE, body);
            if (s.getItem().getCount() == before) refused.add(s.index);
            return;
        }
        body.closeContainer();
        LOG.info("unloaded, {} slots free", Hands.free(mc));
        if (Hands.free(mc) < 3) stop("The chest is full."); else free();
    }

    // ---- night

    private BlockPos bed() {
        BlockPos me = body.blockPosition(); List<BlockPos> beds = new ArrayList<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = -48; x <= 48; x++) for (int z = -48; z <= 48; z++) for (int y = -20; y <= 24; y++) {
            BlockState s = mc.level.getBlockState(m.setWithOffset(me, x, y, z));
            if (s.getBlock() instanceof BedBlock && s.getValue(BedBlock.PART) == BedPart.HEAD && !s.getValue(BedBlock.OCCUPIED) && ready(m.immutable())) beds.add(m.immutable());
        }
        return beds.isEmpty() ? null : near(beds).getFirst();
    }

    private void sleep() {
        status = "going to bed";
        BlockPos b = target;
        long day = Math.floorMod(mc.level.getOverworldClockTime(), 24000L);
        if (day < 12500 || day >= 23450) { free(); return; }
        BlockState s = mc.level.getBlockState(b);
        if (!(s.getBlock() instanceof BedBlock) || s.getValue(BedBlock.OCCUPIED)) { postpone(b, 60); free(); return; }
        Predicate<BlockPos> by = p -> Math.abs(p.getY() - b.getY()) <= 1 && p.distSqr(b) <= 4;
        if (!by.test(w.feet()) || !body.onGround()) {
            if (w.go(by, b) == Walker.Result.FAILED) { LOG.info("no way to bed {}", b); postpone(b, 300); free(); }
            return;
        }
        if (jobTicks % 60 == 0) w.use(b); // asks again until nothing dangerous is near and it is late enough
    }

    // ---- food

    private void eat() {
        status = "eating";
        boolean done = body.getFoodData().getFoodLevel() >= 19 || jobTicks > 300 || !Hands.hold(mc, Hands.FOOD);
        if (done && !body.isUsingItem()) { mc.options.keyUse.setDown(false); free(); return; }
        if (!body.isUsingItem() && jobTicks % 5 == 0) mc.gameMode.useItem(body, InteractionHand.MAIN_HAND);
        mc.options.keyUse.setDown(body.isUsingItem());
    }
}
