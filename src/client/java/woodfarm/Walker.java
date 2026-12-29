package woodfarm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Finds ways and moves, looks, breaks and places like a player would. */
final class Walker {
    enum Result { GOING, THERE, FAILED }

    /** Replaces the keyboard while the bot runs. */
    static final class Steering extends ClientInput {
        double x, z; boolean jump, sneak; float yaw;
        void clear() { x = z = 0; jump = sneak = false; }
        @Override public void tick() {
            double r = Math.toRadians(yaw), cos = Math.cos(r), sin = Math.sin(r);
            float left = (float) (x * cos + z * sin), fwd = (float) (-x * sin + z * cos);
            moveVector = new Vec2(left, fwd);
            keyPresses = new Input(fwd > 0.1f, fwd < -0.1f, left > 0.1f, left < -0.1f, jump, sneak, false);
        }
    }

    final Steering steer = new Steering();
    private final Minecraft mc;
    private List<BlockPos> path = List.of();
    private int at, still, tries;
    private double best;
    private BlockPos door;
    /** Cells of growing trees, better walked around. */
    Predicate<BlockPos> avoid = p -> false;
    /** Building up is for getting out of holes, not for reaching something high. */
    boolean build = true;
    /** What to build up with. */
    Predicate<net.minecraft.world.item.ItemStack> fill = Hands.SCAFFOLD;

    Walker(Minecraft mc) { this.mc = mc; }

    private Level level() { return mc.level; }
    BlockPos feet() { Vec3 p = mc.player.position(); return BlockPos.containing(p.x, p.y + 0.4, p.z); }

    // ---- what the world is like

    private double height(BlockPos p) { VoxelShape s = level().getBlockState(p).getCollisionShape(level(), p); return s.isEmpty() ? 0 : s.max(Direction.Axis.Y); }
    boolean leaves(BlockPos p) { BlockState s = level().getBlockState(p); return s.is(BlockTags.LEAVES) && s.hasProperty(LeavesBlock.PERSISTENT) && !s.getValue(LeavesBlock.PERSISTENT); }
    private static boolean opens(BlockState s) { return s.getBlock() instanceof DoorBlock d && d.type().canOpenByHand() || s.getBlock() instanceof FenceGateBlock; }
    private static boolean closed(BlockState s) { return opens(s) && !s.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN); }

    private boolean harmful(BlockState s) {
        return !s.getFluidState().isEmpty() || s.is(BlockTags.FIRE) || s.is(BlockTags.CAMPFIRES) || s.is(Blocks.CACTUS) || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(Blocks.COBWEB) || s.is(Blocks.POWDER_SNOW) || s.is(Blocks.WITHER_ROSE) || s.is(Blocks.MAGMA_BLOCK);
    }

    /** Extra cost of having the body in this cell, negative if impossible. */
    private double body(BlockPos p, boolean feet) {
        BlockState s = level().getBlockState(p);
        if (harmful(s)) return -1;
        if (opens(s)) return closed(s) ? 3 : 0.5;
        double h = height(p);
        if (h == 0 || feet && h <= 0.5) return 0;
        return leaves(p) ? 4 : -1;
    }

    private boolean floor(BlockPos feet) {
        double h = height(feet);
        if (h > 0 && h <= 0.5) return true;
        BlockPos b = feet.below(); BlockState s = level().getBlockState(b);
        if (harmful(s) || opens(s)) return false;
        double f = height(b);
        return f > 0.5 && f <= 1.0;
    }

    /** Cost of standing here, negative if impossible. */
    double stand(BlockPos feet) {
        double a = body(feet, true), b = a < 0 ? -1 : body(feet.above(), false);
        if (b < 0 || !floor(feet)) return -1;
        return a + b + (avoid.test(feet) ? 4 : 0) + (level().getBlockState(feet.below()).is(Blocks.FARMLAND) ? 12 : 0);
    }

    // ---- finding a way

    private record Node(BlockPos p, double f) {}

    private List<BlockPos> find(Predicate<BlockPos> goal, BlockPos hint, int limit) {
        BlockPos from = feet();
        if (!goal.test(from) && !floor(from)) from = nearestFloor(from);
        int drop = mc.player.getHealth() >= 16 ? 6 : 3; // every block beyond three costs half a heart
        int scaffold = build ? Math.min(24, Hands.count(mc, Hands.SCAFFOLD)) : 0;
        Map<BlockPos, Double> g = new HashMap<>(); Map<BlockPos, BlockPos> prev = new HashMap<>();
        PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
        g.put(from, 0.0); open.add(new Node(from, 0));
        java.util.Set<BlockPos> done = new java.util.HashSet<>();
        while (!open.isEmpty() && done.size() < limit) {
            BlockPos p = open.poll().p;
            if (!done.add(p)) continue;
            if (goal.test(p)) { List<BlockPos> way = new ArrayList<>(); for (BlockPos q = p; q != null; q = prev.get(q)) way.add(q); Collections.reverse(way); return way; }
            double base = g.get(p);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos q = p.relative(d);
                double c = stand(q);
                if (c >= 0) reach(p, q, base + 1 + c, g, prev, open, hint);
                else if (body(q, true) >= 0 && body(q.above(), false) >= 0) { // down
                    BlockPos low = q;
                    for (int i = 0; i < drop; i++) {
                        low = low.below();
                        if (body(low, true) < 0) break;
                        if (stand(low) >= 0) { reach(p, low, base + 1.5 + i + Math.max(0, i - 2) * 10 + stand(low) + body(q, true) + body(q.above(), false), g, prev, open, hint); break; }
                    }
                }
                double head = body(p.above(2), false), up = stand(q.above());
                if (head >= 0 && up >= 0 && c < 0) reach(p, q.above(), base + 2 + head + up, g, prev, open, hint);
                Direction e = d.getClockWise(); BlockPos diag = q.relative(e), other = p.relative(e);
                if (stand(diag) == 0 && c == 0 && stand(other) == 0) reach(p, diag, base + 1.42, g, prev, open, hint);
            }
            // down from a tree top: through the leaves underfoot
            if (leaves(p.below())) for (int i = 1; i <= 3; i++) {
                BlockPos low = p.below(i);
                if (body(low, true) < 0) break;
                if (floor(low)) { reach(p, low, base + 4 + i, g, prev, open, hint); break; }
            }
            // out of a hole: build up below the feet
            if (scaffold > 0 && base < 24.0 * 12 && body(p.above(2), false) == 0 && height(p) == 0 && (floor(p) || prev.get(p) != null)) reach(p, p.above(), base + 12, g, prev, open, hint);
        }
        return null;
    }

    private void reach(BlockPos from, BlockPos to, double cost, Map<BlockPos, Double> g, Map<BlockPos, BlockPos> prev, PriorityQueue<Node> open, BlockPos hint) {
        if (cost >= g.getOrDefault(to, 1e9)) return;
        to = to.immutable(); g.put(to, cost); prev.put(to, from);
        double h = hint == null ? 0 : Math.sqrt(hint.distSqr(to)) * 0.95;
        open.add(new Node(to, cost + h));
    }

    /** Standing over an edge: the cell below the middle of the body is not the one that carries it. */
    private BlockPos nearestFloor(BlockPos p) {
        BlockPos bestP = p; double bestD = 9;
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) for (int y = 0; y >= -1; y--) {
            BlockPos q = p.offset(x, y, z); double d = Vec3.atBottomCenterOf(q).distanceToSqr(mc.player.position());
            if (stand(q) >= 0 && d < bestD) { bestD = d; bestP = q; }
        }
        return bestP;
    }

    // ---- going

    void forget() { path = List.of(); at = still = tries = 0; }

    /** Call every tick with the same goal until it is THERE or FAILED. */
    Result go(Predicate<BlockPos> goal, BlockPos hint) {
        if (shutDoor()) return Result.GOING;
        if (path.isEmpty()) {
            if (goal.test(feet()) && mc.player.onGround()) { forget(); return Result.THERE; }
            if (!mc.player.onGround() && !mc.player.isInWater()) return Result.GOING;
            if (++tries > 6) { forget(); return Result.FAILED; }
            List<BlockPos> way = find(goal, hint, 30000);
            if (way == null) { forget(); return Result.FAILED; }
            path = way; at = 0; still = 0; best = 1e9;
        }
        if (at >= path.size()) { path = List.of(); if (goal.test(feet())) { forget(); return Result.THERE; } return Result.GOING; }
        BlockPos next = path.get(at);
        double d = Vec3.atBottomCenterOf(next).distanceTo(mc.player.position());
        if (d < best - 0.05) { best = d; still = 0; }
        if (++still > 70 || d > 8) { path = List.of(); if (still > 70 && tries > 2) wriggle(); return Result.GOING; }
        BlockPos before = at > 0 ? path.get(at - 1) : feet();
        if (step(before, next)) { at++; best = 1e9; still = 0; }
        return Result.GOING;
    }

    private void wriggle() { double a = mc.level.getRandom().nextDouble() * Math.PI * 2; steer.x = Math.cos(a); steer.z = Math.sin(a); steer.jump = true; }

    /** One cell further; true on arrival. Opens doors, cuts leaves, jumps and builds up as needed. */
    boolean step(BlockPos from, BlockPos to) {
        Vec3 p = mc.player.position();
        if (to.getX() == from.getX() && to.getZ() == from.getZ() && to.getY() > from.getY()) return pillar(to);
        if (to.getX() == from.getX() && to.getZ() == from.getZ() && to.getY() < from.getY()) {
            moveTo(to.getX() + 0.5, to.getZ() + 0.5);
            for (int y = from.getY() - 1; y >= to.getY(); y--) if (leaves(to.atY(y))) { mine(to.atY(y)); return false; }
            return mc.player.onGround() && Math.abs(p.y - to.getY()) < 0.6;
        }
        for (BlockPos c : new BlockPos[]{to.getY() > from.getY() ? from.above(2) : to, to.above(), to, to.getY() < from.getY() ? to.atY(from.getY() + 1) : to, to.getY() < from.getY() ? to.atY(from.getY()) : to}) {
            if (leaves(c)) { mine(c); return false; }
            if (closed(level().getBlockState(c))) { still = Math.min(still, 40); if (slow()) click(c, Direction.UP); door = c.immutable(); return false; }
        }
        lookAhead(to);
        moveTo(to.getX() + 0.5, to.getZ() + 0.5);
        double away = Math.hypot(to.getX() + 0.5 - p.x, to.getZ() + 0.5 - p.z);
        if (to.getY() > p.y + 0.6 && away < 1.45 && mc.player.onGround()) steer.jump = true;
        if (mc.player.isInWater()) steer.jump = true;
        return away < 0.25 && Math.abs(p.y - to.getY()) < 0.6 && (mc.player.onGround() || mc.player.isInWater());
    }

    private boolean pillar(BlockPos to) {
        Vec3 p = mc.player.position();
        double away = Math.hypot(to.getX() + 0.5 - p.x, to.getZ() + 0.5 - p.z);
        moveTo(to.getX() + 0.5, to.getZ() + 0.5);
        if (p.y >= to.getY() - 0.1 && mc.player.onGround()) return true;
        if (away > 0.25) return false;
        BlockPos fill = to.below();
        if (!Hands.hold(mc, this.fill)) return false;
        look(new Vec3(p.x, fill.getY(), p.z));
        if (mc.player.onGround()) steer.jump = true;
        else if (p.y > fill.getY() + 1.02 && height(fill) == 0) place(fill.below(), Direction.UP);
        return false;
    }

    /** Doors are shut behind the player, mobs stay out. */
    private boolean shutDoor() {
        if (door == null) return false;
        double d = Vec3.atBottomCenterOf(door).distanceTo(mc.player.position());
        BlockState s = level().getBlockState(door);
        if (d > 4 || !opens(s)) { door = null; return false; }
        boolean passed = at > 0 && !path.isEmpty() && path.subList(Math.min(at, path.size()), path.size()).stream().noneMatch(q -> q.equals(door) || q.above().equals(door));
        if (!passed || d < 1.1 || closed(s) || !slow()) return false;
        click(door, Direction.UP); door = null;
        return true;
    }

    /** Walks to a point and brakes in time. */
    void moveTo(double x, double z) {
        Vec3 p = mc.player.position(), v = mc.player.getDeltaMovement();
        double lead = mc.player.onGround() ? 1.3 : 5, gain = mc.player.onGround() ? 3 : 5;
        double wx = (x - p.x - v.x * lead) * gain, wz = (z - p.z - v.z * lead) * gain, l = Math.hypot(wx, wz);
        if (l > 1) { wx /= l; wz /= l; }
        steer.x = wx; steer.z = wz;
    }

    // ---- looking and working

    private float pitch;
    private boolean turned;

    void begin() { steer.clear(); turned = false; }
    void end() { steer.yaw = mc.player.getYRot(); }

    /** Turns towards a point; true once it is in view. */
    boolean look(Vec3 to) {
        Vec3 d = to.subtract(mc.player.getEyePosition());
        double flat = Math.hypot(d.x, d.z);
        float yaw = flat < 0.15 ? mc.player.getYRot() : (float) Math.toDegrees(Math.atan2(-d.x, d.z)), pit = (float) -Math.toDegrees(Math.atan2(d.y, flat));
        float dy = Mth.wrapDegrees(yaw - mc.player.getYRot()), dp = pit - mc.player.getXRot();
        if (!turned) { mc.player.setYRot(mc.player.getYRot() + Mth.clamp(dy, -35, 35)); mc.player.setXRot(Mth.clamp(mc.player.getXRot() + Mth.clamp(dp, -30, 30), -90, 90)); turned = true; }
        return Math.abs(dy) < 40 && Math.abs(dp) < 35;
    }

    private void lookAhead(BlockPos to) {
        BlockPos far = path.isEmpty() ? to : path.get(Math.min(path.size() - 1, at + 2));
        look(new Vec3(far.getX() + 0.5, mc.player.getEyeY() - 0.3, far.getZ() + 0.5));
    }

    boolean near(BlockPos p) { return new AABB(p).distanceToSqr(mc.player.getEyePosition()) < 4.4 * 4.4; }
    private boolean slow() { return mc.player.tickCount % 6 == 0; }

    /** Breaks one block; true when it is gone. */
    boolean mine(BlockPos p) {
        BlockState s = level().getBlockState(p);
        if (s.isAir()) return true;
        if (s.is(BlockTags.LEAVES)) Hands.holdNoTool(mc); else if (!Hands.hold(mc, Hands.AXE)) return false;
        Vec3 mid = Vec3.atCenterOf(p), eye = mc.player.getEyePosition();
        if (!look(mid) || !mc.player.onGround()) return false;
        Vec3 d = eye.subtract(mid);
        Direction side = Direction.getApproximateNearest(d.x, d.y, d.z);
        if (mc.gameMode.continueDestroyBlock(p, side)) mc.player.swing(InteractionHand.MAIN_HAND);
        return false;
    }

    private void click(BlockPos p, Direction side) {
        Vec3 hit = Vec3.atCenterOf(p); look(hit);
        if (mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(hit, side, p, false)).consumesAction()) mc.player.swing(InteractionHand.MAIN_HAND);
    }
    void use(BlockPos p) { click(p, Direction.UP); }

    /** Clicks the given side of a block with the held item. */
    void place(BlockPos on, Direction side) {
        Vec3 hit = Vec3.atCenterOf(on).add(side.getStepX() * 0.5, side.getStepY() * 0.5, side.getStepZ() * 0.5); look(hit);
        if (mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(hit, side, on, false)).consumesAction()) mc.player.swing(InteractionHand.MAIN_HAND);
    }
}
