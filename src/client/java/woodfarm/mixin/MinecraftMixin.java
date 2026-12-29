package woodfarm.mixin;

import woodfarm.WoodFarm;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla aborts block breaking on every tick in which the attack key is up. */
@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void woodfarm$keepBreaking(boolean down, CallbackInfo ci) { if (WoodFarm.BOT.running()) ci.cancel(); }
}
