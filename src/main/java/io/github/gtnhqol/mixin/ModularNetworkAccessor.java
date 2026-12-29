package io.github.gtnhqol.mixin;

import com.cleanroommc.modularui.network.ModularNetworkSide;
import com.cleanroommc.modularui.value.sync.ModularSyncManager;

import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = ModularNetworkSide.class, remap = false)
public interface ModularNetworkAccessor {

    @Accessor("inverseActiveScreens")
    Reference2IntOpenHashMap<ModularSyncManager> gqol$getScreens();

    @Invoker("deactivate")
    void gqol$deactivate(int networkId, boolean dispose);
}
