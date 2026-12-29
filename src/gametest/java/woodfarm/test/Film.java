package woodfarm.test;

import net.minecraft.world.phys.Vec3;

/** A camera beside the player, for the pictures in the readme. */
public final class Film {
    public static boolean on;
    public static Vec3 from = Vec3.ZERO, to = Vec3.ZERO;
    public static float yaw() { return (float) Math.toDegrees(Math.atan2(from.x - to.x, to.z - from.z)); }
    public static float pitch() { return (float) -Math.toDegrees(Math.atan2(to.y - from.y, Math.hypot(to.x - from.x, to.z - from.z))); }
}
