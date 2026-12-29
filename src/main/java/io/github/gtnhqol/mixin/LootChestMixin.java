package io.github.gtnhqol.mixin;

import net.minecraft.inventory.IInventory;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.WeightedRandomChestContent;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Random;

@Mixin(WeightedRandomChestContent.class)
public abstract class LootChestMixin {
    @Inject(method = "generateChestContents", at = @At("RETURN"))
    private static void gqol$markLoot(
            Random random,
            WeightedRandomChestContent[] loot,
            IInventory inv,
            int count,
            CallbackInfo callback) {
        if (inv instanceof TileEntity)
            io.github.gtnhqol.server.ChestOrigin.markGenerated((TileEntity) inv);
    }
}
