package io.github.gtnhqol.mixin;

import io.github.gtnhqol.editor.player.PlayerInventoryUI;

import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.play.server.S2EPacketCloseWindow;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(NetHandlerPlayClient.class)
public abstract class InventoryEditorClientWindowMixin {

    @Inject(method = "handleCloseWindow", at = @At("HEAD"), cancellable = true)
    private void gqol$ignorePreviousEditorClose(S2EPacketCloseWindow packet, CallbackInfo ci) {
        net.minecraft.entity.player.EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        if (player != null
                && PlayerInventoryUI.isEditor(player)
                && player.openContainer.windowId
                        != (((ServerCloseWindowPacketAccessor) packet).gqol$getWindowId() & 255))
            ci.cancel();
    }
}
