package io.github.gtnhqol.mixin;

import net.minecraft.network.play.server.S2EPacketCloseWindow;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(S2EPacketCloseWindow.class)
public interface ServerCloseWindowPacketAccessor {

    @Accessor("field_148896_a")
    int gqol$getWindowId();
}
