package woodfarm;

import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** What is carried and what is held. */
final class Hands {
    static final Predicate<ItemStack> LOG = s -> s.is(Items.SPRUCE_LOG), SAPLING = s -> s.is(Items.SPRUCE_SAPLING), BONE_MEAL = s -> s.is(Items.BONE_MEAL);
    static final Predicate<ItemStack> AXE = s -> s.is(ItemTags.AXES) && !worn(s), SWORD = s -> (s.is(ItemTags.SWORDS) || s.is(ItemTags.AXES)) && !worn(s);
    static final Predicate<ItemStack> SCAFFOLD = s -> s.is(Items.DIRT) || s.is(Items.COBBLESTONE) || s.is(Items.SPRUCE_LOG);
    private static final Set<Item> BAD_FOOD = Set.of(Items.ROTTEN_FLESH, Items.SPIDER_EYE, Items.CHICKEN, Items.PUFFERFISH, Items.POISONOUS_POTATO, Items.CHORUS_FRUIT, Items.SUSPICIOUS_STEW, Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE);
    static final Predicate<ItemStack> FOOD = s -> s.has(DataComponents.FOOD) && !BAD_FOOD.contains(s.getItem());

    /** Keeps the last uses, so that no enchanted tool ever breaks. */
    private static boolean worn(ItemStack s) { return s.isDamageableItem() && s.getMaxDamage() - s.getDamageValue() <= 12; }

    static int count(Minecraft mc, Predicate<ItemStack> what) { int n = 0; Inventory inv = mc.player.getInventory(); for (int i = 0; i < 36; i++) if (what.test(inv.getItem(i))) n += inv.getItem(i).getCount(); return n; }
    static int free(Minecraft mc) { int n = 0; for (int i = 0; i < 36; i++) if (mc.player.getInventory().getItem(i).isEmpty()) n++; return n; }

    /** Puts a matching item into the hand; false if there is none. Takes from the backpack if needed. */
    static boolean hold(Minecraft mc, Predicate<ItemStack> what) {
        Inventory inv = mc.player.getInventory();
        if (what.test(inv.getSelectedItem())) return true;
        for (int i = 0; i < 9; i++) if (what.test(inv.getItem(i))) { inv.setSelectedSlot(i); return true; }
        if (mc.player.containerMenu != mc.player.inventoryMenu) return false;
        for (int i = 9; i < 36; i++) if (what.test(inv.getItem(i))) {
            int to = -1;
            for (int h = 0; h < 9 && to < 0; h++) if (inv.getItem(h).isEmpty()) to = h;
            for (int h = 0; h < 9 && to < 0; h++) if (LOG.or(SAPLING).test(inv.getItem(h))) to = h;
            for (int h = 8; h >= 0 && to < 0; h--) if (!inv.getItem(h).isDamageableItem()) to = h;
            if (to < 0) to = 8;
            mc.gameMode.handleContainerInput(mc.player.inventoryMenu.containerId, i, to, ContainerInput.SWAP, mc.player);
            inv.setSelectedSlot(to);
            return true;
        }
        return false;
    }

    /** Leaves would wear down the axe. */
    static void holdNoTool(Minecraft mc) {
        Inventory inv = mc.player.getInventory();
        if (!inv.getSelectedItem().isDamageableItem()) return;
        for (int i = 0; i < 9; i++) if (!inv.getItem(i).isDamageableItem()) { inv.setSelectedSlot(i); return; }
    }
}
