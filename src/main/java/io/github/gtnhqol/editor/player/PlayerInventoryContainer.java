package io.github.gtnhqol.editor.player;

import com.cleanroommc.modularui.screen.ModularContainer;

import io.github.gtnhqol.editor.TeamEditor;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentTranslation;

import java.io.IOException;

/** Native container transactions with a persistence boundary and stale-session rejection. */
final class PlayerInventoryContainer extends ModularContainer {

    private final PlayerInventoryUI.Data data;
    private int refreshTicks;

    PlayerInventoryContainer(PlayerInventoryUI.Data data) {
        this.data = data;
    }

    @Override
    public ItemStack slotClick(int slot, int button, int mode, EntityPlayer player) {
        if (player.worldObj.isRemote) return super.slotClick(slot, button, mode, player);
        InventoryEditors.Session session = data.session;
        if (!InventoryEditors.INSTANCE.valid(session)) return null;
        // Real inventory transfers only. World drops and creative clones cannot be rolled back.
        if (slot < 0 && slot != -999
                || slot == -999 && mode != 5
                || mode == 3
                || mode == 4
                || mode < 0
                || mode > 6
                || mode == 2 && session.viewer == session.online) return null;
        if (slot >= inventorySlots.size()) return null;
        ItemStack[] before = null;
        ItemStack[] viewerBefore = snapshot(player);
        ItemStack cursor = PlayerInventorySection.copy(player.inventory.getItemStack());
        try {
            ItemStack[] shown = session.section.snapshot();
            InventoryEditors.INSTANCE.refresh(session);
            if (!PlayerInventorySection.same(shown, session.section.snapshot())) {
                detectAndSendChanges();
                ((EntityPlayerMP) player).sendContainerToPlayer(this);
                return null;
            }
            before = session.section.snapshot();
            ItemStack result = super.slotClick(slot, button, mode, player);
            ItemStack[] after = session.section.snapshot();
            boolean changed = !PlayerInventorySection.same(before, after);
            if (changed) session.section.inventory.markDirty();
            if (changed
                    || !PlayerInventorySection.same(viewerBefore, snapshot(player))
                    || !ItemStack.areItemStacksEqual(cursor, player.inventory.getItemStack()))
                InventoryTransactions.commit(session, before, after);
            return result;
        } catch (InventoryTransactions.PendingTransactionException e) {
            TeamEditor.LOG.error(
                    "Inventory transaction needs recovery before either player can continue", e);
            InventoryEditors.INSTANCE.quarantine(session);
            return null;
        } catch (IOException | RuntimeException e) {
            // Offline writes are atomic. Put both inventories and the real cursor back on failure.
            if (before != null) session.section.restore(before);
            restore(player, viewerBefore);
            player.inventory.setItemStack(cursor);
            TeamEditor.LOG.error("Inventory edit failed for {}", session.profile.getId(), e);
            player.addChatMessage(new ChatComponentTranslation("ui.gtnhqol.editor.save_failed"));
            player.closeScreen();
            return null;
        }
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (!isClient() && ++refreshTicks >= 5) {
            refreshTicks = 0;
            try {
                if (InventoryEditors.INSTANCE.reconnectIfChanged(data.session)) return;
                if (!InventoryEditors.INSTANCE.valid(data.session)) getPlayer().closeScreen();
                else InventoryEditors.INSTANCE.refresh(data.session);
            } catch (IOException | RuntimeException e) {
                getPlayer().closeScreen();
            }
        }
    }

    @Override
    public void onContainerClosed(EntityPlayer player) {
        if (!player.worldObj.isRemote) {
            InventoryTransactions.returnCursor((EntityPlayerMP) player);
            InventoryEditors.INSTANCE.close(data.session);
            try {
                InventoryTransactions.savePlayer((EntityPlayerMP) player);
            } catch (InventoryTransactions.PendingTransactionException e) {
                TeamEditor.LOG.error("Closed inventory transaction needs recovery", e);
                InventoryEditors.INSTANCE.quarantine(data.session);
            } catch (IOException e) {
                TeamEditor.LOG.error(
                        "Cannot flush closed inventory editor for {}", player.getUniqueID(), e);
            }
        }
        super.onContainerClosed(player);
    }

    private static ItemStack[] snapshot(EntityPlayer player) {
        ItemStack[] result = new ItemStack[player.inventory.getSizeInventory()];
        for (int i = 0; i < result.length; i++)
            result[i] = PlayerInventorySection.copy(player.inventory.getStackInSlot(i));
        return result;
    }

    private static void restore(EntityPlayer player, ItemStack[] stacks) {
        for (int i = 0; i < stacks.length; i++)
            player.inventory.setInventorySlotContents(i, stacks[i]);
    }
}
