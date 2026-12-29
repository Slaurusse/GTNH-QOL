package io.github.gtnhqol;

import cpw.mods.fml.client.IModGuiFactory;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

import java.util.Collections;
import java.util.Set;

public final class OptionsFactory implements IModGuiFactory {
    public void initialize(Minecraft mc) {}

    public Class<? extends GuiScreen> mainConfigGuiClass() {
        return Options.class;
    }

    public Set<RuntimeOptionCategoryElement> runtimeGuiCategories() {
        return Collections.emptySet();
    }

    public RuntimeOptionGuiHandler getHandlerFor(RuntimeOptionCategoryElement e) {
        return null;
    }
}
