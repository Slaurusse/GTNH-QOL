package io.github.gtnhqol.editor.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraftforge.common.config.Configuration;

import java.io.File;

/** Client navigation preferences, separate from gameplay state and server data. */
public final class UiMemory {

    private static Configuration config;

    private UiMemory() {}

    private static Configuration config() {
        if (config == null) {
            config =
                    new Configuration(
                            new File(Minecraft.getMinecraft().mcDataDir, "config/gtnhqol-ui.cfg"));
            config.load();
        }
        return config;
    }

    public static String text(String key, String fallback) {
        return config().get("navigation", key, fallback).getString();
    }

    public static int number(String key, int fallback) {
        return Math.max(0, config().get("navigation", key, fallback).getInt(fallback));
    }

    public static void put(String key, String value) {
        config().get("navigation", key, "").set(value);
    }

    public static void put(String key, int value) {
        config().get("navigation", key, 0).set(Math.max(0, value));
    }

    public static void save() {
        if (config != null && config.hasChanged()) config.save();
    }
}
