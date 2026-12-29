package io.github.gtnhqol;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.relauncher.Side;

@Mod(
        modid = "gtnhqol",
        name = "GTNH QOL",
        version = Tags.VERSION,
        acceptedMinecraftVersions = "[1.7.10]",
        acceptableRemoteVersions = "*",
        dependencies = "after:NotEnoughItems;after:modularui2",
        guiFactory = "io.github.gtnhqol.OptionsFactory")
public final class Qol {
    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent e) {
        if (e.getSide() == Side.CLIENT) io.github.gtnhqol.editor.player.PlayerInventoryUI.init();
        if (e.getSide() == Side.CLIENT) Settings.load(e.getSuggestedConfigurationFile());
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent e) {
        if (e.getSide() == Side.CLIENT) Client.start();
    }
}
