package io.github.gtnhqol.mixin;

import net.minecraft.network.play.client.C0DPacketCloseWindow;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(C0DPacketCloseWindow.class)
public interface CloseWindowPacketAccessor {

    @Accessor("field_149556_a")
    int gqol$getWindowId();
}
