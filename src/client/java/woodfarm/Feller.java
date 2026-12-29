package woodfarm;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;

/** Fells one 2x2 spruce: cuts a spiral staircase up through the trunk and cuts the rest from the middle on the way down. */
final class Feller {
    enum Result { WORKING, DONE, FAILED }
    private enum Phase { ENTER, INSIDE, UP, TOP, DOWN }

    static final int[][] RING = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};

    private final Minecraft mc;
    private final Walker w;
    final BlockPos base;
    /** Columns of the trunk: 4, or 1 for a small spruce, which is climbed by building up with its own logs. */
    private final int size;
    /** Climbs one column by building up with logs: small spruces, and big ones whose staircase is broken. */
    private boolean pillar;
    private Phase phase = Phase.ENTER;
    private int first, turn = 1, n, stuck, waited;
    private BlockPos entry;
    String why = "";

    Feller(Minecraft mc, Walker w, BlockPos base, int size) { this.mc = mc; this.w = w; this.base = base; this.size = size; pillar = size == 1; w.forget(); w.fill = pillar ? Hands.LOG : Hands.SCAFFOLD; }

    static boolean log(Minecraft mc, BlockPos p) { return mc.level.getBlockState(p).is(Blocks.SPRUCE_LOG); }

    /** Highest log of the trunk or base - 1. */
    static int top(Minecraft mc, BlockPos base) { return top(mc, base, 4); }
    static int top(Minecraft mc, BlockPos base, int size) {
        for (int y = base.getY() + 45; y >= base.getY(); y--) for (int i = 0; i < size; i++) if (log(mc, new BlockPos(base.getX() + RING[i][0], y, base.getZ() + RING[i][1]))) return y;
        return base.getY() - 1;
    }

    private BlockPos column(int s, int y) { int[] c = RING[pillar ? first : Math.floorMod(first + turn * s, 4)]; return new BlockPos(base.getX() + c[0], y, base.getZ() + c[1]); }
    /** The block one stands on after s steps; step 0 is the ground. */
    private BlockPos stepBlock(int s) { return column(s, base.getY() + s - 1); }
    private boolean solid(BlockPos p) { return !mc.level.getBlockState(p).getCollisionShape(mc.level, p).isEmpty(); }
    private int needed() { return Math.max(0, top(mc, base, size) - base.getY() - 5); }

    /** A tree that is already half cut only allows the staircase it was cut with. */
    private boolean choose(int column) {
        if (pillar) { first = column; return true; }
        for (int t : new int[]{1, -1}) {
            first = column; turn = t; boolean ok = true;
            for (int s = 1; s <= needed() && ok; s++) ok = solid(stepBlock(s));
            if (ok) return true;
        }
        return false;
    }

    /** Which column lies next to this outside cell, or -1. */
    private int beside(BlockPos p) {
        if (Math.abs(p.getY() - base.getY()) > 1) return -1;
        for (int i = 0; i < size; i++) for (Direction d : Direction.Plane.HORIZONTAL) {
            int x = base.getX() + RING[i][0] + d.getStepX(), z = base.getZ() + RING[i][1] + d.getStepZ();
            if (p.getX() == x && p.getZ() == z && !inside(p)) return i;
        }
        return -1;
    }
    private boolean inside(BlockPos p) { int x = p.getX() - base.getX(), z = p.getZ() - base.getZ(); int w = size == 1 ? 0 : 1; return x >= 0 && x <= w && z >= 0 && z <= w; }

    private Result fail(String s) { why = s; return Result.FAILED; }

    /** Clears one cell of trunk or leaves. 1 = free, 0 = working, -1 = something else is in the way. */
    private int clear(BlockPos p) {
        if (!solid(p)) return 1;
        if (!log(mc, p) && !w.leaves(p)) return -1;
        w.mine(p);
        return 0;
    }

    private int clearAll(BlockPos... cells) { for (BlockPos p : cells) { int r = clear(p); if (r != 1) return r; } return 1; }

    int size() { return size; }
    boolean up() { return phase != Phase.ENTER && n > 0; }
    String status() { return phase == Phase.DOWN ? "cutting from the top" : phase == Phase.UP ? "up, step " + n + " of " + needed() : phase == Phase.TOP ? "cutting the tip" : "walking to the trunk"; }

    Result tick() {
        int g = base.getY();
        switch (phase) {
            case ENTER -> {
                Walker.Result r = w.go(p -> { int c = beside(p); return c >= 0 && choose(c); }, base);
                if (r == Walker.Result.FAILED && !pillar) { pillar = true; w.fill = Hands.LOG; break; }
                if (r == Walker.Result.FAILED) return fail("No way to the trunk.");
                if (r == Walker.Result.THERE) { entry = w.feet(); choose(beside(entry)); n = 0; stuck = 0; phase = Phase.INSIDE; }
            }
            case INSIDE -> {
                int r = clearAll(column(0, g), column(0, g + 1), column(0, g + 2));
                if (r < 0) return fail("There is a foreign block in the trunk.");
                if (r == 1 && move(entry, column(0, g))) phase = Phase.UP;
            }
            case UP -> {
                if (n >= needed()) { phase = Phase.TOP; break; }
                int feet = g + n;
                if (pillar) {
                    int free = clear(column(0, feet + 2));
                    if (free < 0) return fail("There is a foreign block in the trunk.");
                    if (Hands.count(mc, Hands.LOG) == 0) { if (++waited > 200) return fail("No logs to build up with."); break; }
                    if (free == 1 && move(column(0, feet), column(0, feet + 1))) n++;
                    break;
                }
                int r = clearAll(column(n, feet + 2), column(n + 1, feet + 1), column(n + 1, feet + 2), column(n + 1, feet + 3));
                if (r < 0) return fail("There is a foreign block in the trunk.");
                if (r == 0) break;
                if (!solid(stepBlock(n + 1))) return fail("A step is missing.");
                if (move(column(n, feet), column(n + 1, feet + 1))) n++;
            }
            case TOP -> {
                for (int y = g + n; y <= top(mc, base, size); y++) for (int i = 0; i < size; i++) {
                    BlockPos p = new BlockPos(base.getX() + RING[i][0], y, base.getZ() + RING[i][1]);
                    if (!log(mc, p) || isStep(p)) continue;
                    if (!w.near(p)) return fail("A part of the trunk is out of reach.");
                    hover();
                    w.mine(p);
                    return Result.WORKING;
                }
                phase = Phase.DOWN;
            }
            case DOWN -> {
                // in the middle of the four columns the feet rest on whichever log is highest: cut it, drop one block, repeat
                int y = top(mc, base, size);
                if (y < g) return Result.DONE;
                n = y - g + 1;
                double mid = size == 1 ? 0.5 : 1;
                w.moveTo(base.getX() + mid, base.getZ() + mid);
                if (Math.hypot(mc.player.getX() - base.getX() - mid, mc.player.getZ() - base.getZ() - mid) > 0.2) break;
                for (int i = 0; i < size; i++) { BlockPos p = new BlockPos(base.getX() + RING[i][0], y, base.getZ() + RING[i][1]); if (log(mc, p)) { w.mine(p); break; } }
            }
        }
        return Result.WORKING;
    }

    private boolean isStep(BlockPos p) { for (int s = 1; s <= n; s++) if (pillar ? column(0, base.getY() + s - 1).equals(p) : stepBlock(s).equals(p)) return true; return false; }
    private void hover() { hover(column(n, base.getY() + n)); }
    private void hover(BlockPos cell) { w.moveTo(cell.getX() + 0.5, cell.getZ() + 0.5); }

    private boolean move(BlockPos from, BlockPos to) { return w.step(from, to); }

    /** The player is no longer where the staircase says. */
    boolean lost() {
        if (phase == Phase.ENTER || phase == Phase.INSIDE) { stuck = 0; return false; }
        double dy = mc.player.getY() - (base.getY() + n);
        boolean off = !inside(w.feet()) || dy < -1.6 || dy > 2.2;
        stuck = off ? stuck + 1 : 0;
        return stuck > 25;
    }
}
