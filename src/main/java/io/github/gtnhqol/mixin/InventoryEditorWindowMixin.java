package io.github.gtnhqol.mixin;

import io.github.gtnhqol.editor.player.PlayerInventoryUI;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.play.client.C0DPacketCloseWindow;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(NetHandlerPlayServer.class)
public abstract class InventoryEditorWindowMixin {

    @Shadow public EntityPlayerMP playerEntity;

    @Inject(method = "processCloseWindow", at = @At("HEAD"), cancellable = true)
    private void gqol$ignorePreviousEditorClose(C0DPacketCloseWindow packet, CallbackInfo ci) {
        if (PlayerInventoryUI.isStaleClose(
                playerEntity, ((CloseWindowPacketAccessor) packet).gqol$getWindowId())) ci.cancel();
    }
}
