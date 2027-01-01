package net.krona.mutagen.menu;

import net.krona.mutagen.block.MachineBlockEntity;
import net.krona.mutagen.block.MedCapsuleBlockEntity;
import net.krona.mutagen.registry.MutagenBlocks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

public class MedCapsuleMenu extends MachineMenu {
    private static final int SLOTS = 2;

    public MedCapsuleMenu(int id, Inventory inventory) {
        this(id, inventory, new SimpleContainer(SLOTS), new SimpleContainerData(MachineBlockEntity.DATA_COUNT));
    }

    public MedCapsuleMenu(int id, Inventory inventory, Container container, ContainerData data) {
        super(MutagenBlocks.MED_CAPSULE_MENU.get(), id, inventory, container, data, SLOTS);
        addSlot(new Slot(container, MedCapsuleBlockEntity.SLOT_REAGENT, 35, 17) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return MedCapsuleBlockEntity.isReagent(stack);
            }
        });
        addSlot(new Slot(container, MedCapsuleBlockEntity.SLOT_ANTIMUTAGEN, 35, 53) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return MedCapsuleBlockEntity.isAntimutagen(stack);
            }
        });
        addPlayerInventory(inventory);
    }

    public int mode() {
        return data.get(MedCapsuleBlockEntity.DATA_MODE);
    }

    public ItemStack reagent() {
        return container.getItem(MedCapsuleBlockEntity.SLOT_REAGENT);
    }

    public ItemStack antimutagen() {
        return container.getItem(MedCapsuleBlockEntity.SLOT_ANTIMUTAGEN);
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (container instanceof MedCapsuleBlockEntity capsule && player instanceof ServerPlayer serverPlayer) {
            capsule.press(serverPlayer, id);
        }
        return id >= MedCapsuleBlockEntity.MODE_STABILIZE && id <= MedCapsuleBlockEntity.BUTTON_CANCEL;
    }
}
