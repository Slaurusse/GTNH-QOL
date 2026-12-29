package io.github.gtnhqol.mixin;

import com.cleanroommc.modularui.network.ModularNetworkSide;
import com.cleanroommc.modularui.screen.ModularContainer;
import com.cleanroommc.modularui.value.sync.ModularSyncManager;

import io.github.gtnhqol.editor.player.PlayerInventoryUI;

import net.minecraft.entity.player.EntityPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Address editor closes to one screen instead of clearing a newer screen after a reconnect. */
@Mixin(value = ModularNetworkSide.class, remap = false)
public abstract class InventoryEditorModularCloseMixin {

    @Shadow
    public abstract boolean isClient();

    @Shadow
    public abstract void closeContainer(int id, boolean dispose, EntityPlayer player, boolean sync);

    @Inject(
            method = "closeAll(Lnet/minecraft/entity/player/EntityPlayer;Z)V",
            at = @At("HEAD"),
            cancellable = true)
    private void gqol$closeOnlyCurrentEditor(EntityPlayer player, boolean sync, CallbackInfo ci) {
        if (!sync || !isClient() || !PlayerInventoryUI.isEditor(player)) return;
        ModularSyncManager manager = ((ModularContainer) player.openContainer).getSyncManager();
        ModularNetworkAccessor network = (ModularNetworkAccessor) this;
        if (!network.gqol$getScreens().containsKey(manager)) return;
        closeContainer(network.gqol$getScreens().getInt(manager), true, player, true);
        ci.cancel();
    }
}
