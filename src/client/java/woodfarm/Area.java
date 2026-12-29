package woodfarm;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Looks through the marked area for spruces, sapling squares and room for new ones. */
final class Area {
    static final int MAX = 96, SPACING = 6, MOST = 30;
    private final Minecraft mc;
    final int x0, z0, x1, z1, y0, y1;
    /** Single trunks found by the last look; they are felled but not replanted in place. */
    final List<BlockPos> singles = new ArrayList<>();

    Area(Minecraft mc, int[] a) {
        this.mc = mc;
        x0 = Math.min(a[0], a[3]); x1 = Math.max(a[0], a[3]); z0 = Math.min(a[2], a[5]); z1 = Math.max(a[2], a[5]);
        y0 = Math.min(a[1], a[4]) - 5; y1 = Math.max(a[1], a[4]) + 6;
    }

    double distance(BlockPos p) { return Math.hypot(Math.max(0, Math.max(x0 - p.getX(), p.getX() - x1)), Math.max(0, Math.max(z0 - p.getZ(), p.getZ() - z1))); }

    private BlockState at(BlockPos p) { return mc.level.getBlockState(p); }
    private boolean trunk(BlockPos p) { BlockState s = at(p); return s.is(Blocks.SPRUCE_LOG) && s.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y; }
    private boolean soil(BlockPos p) { return Blocks.SPRUCE_SAPLING.defaultBlockState().canSurvive(mc.level, p) && !at(p.below()).is(Blocks.FARMLAND); }

    /** Only trees: at least four high, on soil and with leaves that grew there. Keeps houses standing. */
    private boolean grown(BlockPos base) {
        if (!soil(base)) return false;
        int h = 0; while (trunk(base.above(h))) h++;
        if (h < 4) return false;
        int leaves = 0;
        for (BlockPos p : BlockPos.betweenClosed(base.offset(-2, h - 4, -2), base.offset(3, h + 1, 3))) { BlockState s = at(p); if (s.is(Blocks.SPRUCE_LEAVES) && !s.getValue(LeavesBlock.PERSISTENT) && ++leaves >= 8) return true; }
        return false;
    }

    private static boolean overlaps(int[] t, BlockPos p, int size) { return p.getX() + size > t[0] && p.getX() < t[0] + 2 && p.getZ() + size > t[2] && p.getZ() < t[2] + 2; }

    /** Refreshes the list of 2x2 places; true if it changed. */
    boolean scan(List<int[]> plots) {
        boolean changed = plots.removeIf(t -> t[0] < x0 || t[0] + 1 > x1 || t[2] < z0 || t[2] + 1 > z1);
        singles.clear();
        List<BlockPos> single = new ArrayList<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
            if (!mc.level.hasChunk(x >> 4, z >> 4)) continue;
            for (int y = y0; y <= y1; y++) {
                BlockState s = at(m.set(x, y, z));
                boolean log = s.is(Blocks.SPRUCE_LOG);
                if (!log && !s.is(Blocks.SPRUCE_SAPLING)) continue;
                BlockPos p = m.immutable();
                if (at(p.below()).is(Blocks.SPRUCE_LOG)) continue;
                if (plots.stream().anyMatch(t -> overlaps(t, p, 1))) continue;
                boolean square = x < x1 && z < z1;
                for (int[] c : Feller.RING) square &= at(p.offset(c[0], 0, c[1])).is(s.getBlock());
                if (square && (!log || grown(p)) && plots.stream().noneMatch(t -> overlaps(t, p, 2))) { plots.add(Places.array(p)); changed = true; }
                else if (log && grown(p)) single.add(p);
            }
        }
        for (BlockPos p : single) if (plots.stream().noneMatch(t -> overlaps(t, p, 1))) singles.add(p);
        return changed;
    }

    /** Free ground with open sky, away from other trees and from anything built. */
    BlockPos room(List<int[]> plots) {
        if (plots.size() >= MOST) return null;
        for (int x = x0; x < x1; x++) for (int z = z0; z < z1; z++) {
            int px = x, pz = z;
            if (plots.stream().anyMatch(t -> Math.abs(t[0] - px) < SPACING && Math.abs(t[2] - pz) < SPACING)) continue;
            if (singles.stream().anyMatch(t -> Math.abs(t.getX() - px) < 4 && Math.abs(t.getZ() - pz) < 4)) continue;
            for (int y = y1; y > y0; y--) {
                BlockPos p = new BlockPos(x, y, z);
                if (at(p.below()).getCollisionShape(mc.level, p.below()).isEmpty()) continue;
                if (open(p)) return p;
                break;
            }
        }
        return null;
    }

    private boolean open(BlockPos p) {
        for (int[] c : Feller.RING) {
            BlockPos q = p.offset(c[0], 0, c[1]);
            if (!soil(q) || !at(q).canBeReplaced() || !at(q).getFluidState().isEmpty()) return false;
            for (int i = 1; i < 32; i++) { BlockState s = at(q.above(i)); if (!s.isAir() && !s.is(Blocks.SPRUCE_LEAVES)) return false; }
        }
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-2, 1, -2), p.offset(3, 4, 3))) { BlockState s = at(q); if (!s.is(Blocks.SPRUCE_LEAVES) && !s.getCollisionShape(mc.level, q).isEmpty()) return false; }
        return true;
    }
}
