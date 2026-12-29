package io.github.gtnhqol.editor.player;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.WorldServer;

import java.util.HashMap;
import java.util.Map;

/** Per-viewer navigation belongs to the world, never to the edited player's NBT. */
public final class EditorPreferences extends WorldSavedData {

    private static final String NAME = "gqol-inventory-preferences";
    private final Map<String, String> tabs = new HashMap<>();

    public EditorPreferences(String name) {
        super(name);
    }

    static EditorPreferences get() {
        WorldServer world = MinecraftServer.getServer().worldServerForDimension(0);
        EditorPreferences data =
                (EditorPreferences) world.mapStorage.loadData(EditorPreferences.class, NAME);
        if (data == null) {
            data = new EditorPreferences(NAME);
            world.mapStorage.setData(NAME, data);
        }
        return data;
    }

    String tab(String key) {
        return tabs.getOrDefault(key, "main");
    }

    void tab(String key, String value) {
        if (!value.equals(tabs.put(key, value))) markDirty();
    }

    @Override
    public void readFromNBT(NBTTagCompound root) {
        tabs.clear();
        NBTTagCompound data = root.getCompoundTag("Tabs");
        for (Object key : data.func_150296_c())
            tabs.put((String) key, data.getString((String) key));
    }

    @Override
    public void writeToNBT(NBTTagCompound root) {
        NBTTagCompound data = new NBTTagCompound();
        for (Map.Entry<String, String> entry : tabs.entrySet())
            data.setString(entry.getKey(), entry.getValue());
        root.setTag("Tabs", data);
    }
}
