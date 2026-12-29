package io.github.gtnhqol.mixin;

import com.cleanroommc.modularui.network.IPacket;
import com.cleanroommc.modularui.network.ModularNetwork;
import com.cleanroommc.modularui.network.packets.CloseGuiPacket;
import com.cleanroommc.modularui.screen.ModularContainer;

import io.github.gtnhqol.editor.player.PlayerInventoryUI;

import net.minecraft.network.NetHandlerPlayServer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = CloseGuiPacket.class, remap = false)
public abstract class InventoryEditorModularPacketMixin {

    @Shadow private int networkId;

    @Inject(method = "executeServer", at = @At("HEAD"), cancellable = true)
    private void gqol$ignorePreviousScreen(
            NetHandlerPlayServer handler, CallbackInfoReturnable<IPacket> cir) {
        if (!PlayerInventoryUI.isEditor(handler.playerEntity)) return;
        ModularNetworkAccessor network =
                (ModularNetworkAccessor) ModularNetwork.SERVER.get(handler.playerEntity);
        ModularContainer current = (ModularContainer) handler.playerEntity.openContainer;
        if (network.gqol$getScreens().getInt(current.getSyncManager()) != networkId) {
            network.gqol$deactivate(networkId, true);
            cir.setReturnValue(null);
        }
    }
}
