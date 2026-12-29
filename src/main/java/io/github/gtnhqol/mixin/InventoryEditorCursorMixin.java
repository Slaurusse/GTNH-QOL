package io.github.gtnhqol.mixin;

import io.github.gtnhqol.editor.player.InventoryTransactions;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityPlayer.class)
public abstract class InventoryEditorCursorMixin {

    @Inject(method = "writeEntityToNBT", at = @At("TAIL"))
    private void gqol$saveEditorCursor(NBTTagCompound root, CallbackInfo ci) {
        InventoryTransactions.writeCursor((EntityPlayer) (Object) this, root);
    }
}
