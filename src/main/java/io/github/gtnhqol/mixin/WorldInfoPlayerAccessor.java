package io.github.gtnhqol.mixin;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.storage.WorldInfo;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(WorldInfo.class)
public interface WorldInfoPlayerAccessor {

    @Accessor("playerTag")
    void gqol$setPlayerTag(NBTTagCompound data);
}
