package io.github.gtnhqol.editor.player;

import com.cleanroommc.modularui.api.UIFactory;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.factory.GuiData;
import com.cleanroommc.modularui.factory.GuiManager;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.ModularScreen;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.utils.item.InvWrapper;
import com.cleanroommc.modularui.value.sync.GenericSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.slot.ItemSlot;
import com.cleanroommc.modularui.widgets.slot.ModularSlot;
import com.cleanroommc.modularui.widgets.slot.SlotGroup;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

import io.github.gtnhqol.editor.TeamEditor;
import io.github.gtnhqol.editor.client.ui.CardPanel;
import io.github.gtnhqol.editor.client.ui.PlayerPreview;
import io.github.gtnhqol.editor.client.ui.RememberedList;
import io.github.gtnhqol.editor.client.ui.UiMemory;
import io.github.gtnhqol.editor.client.ui.UiTheme;
import io.github.gtnhqol.editor.client.ui.UiWidgets;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.PacketBuffer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/** The same card components as the GQOL workspace, backed by real server container slots. */
public final class PlayerInventoryUI implements UIFactory<PlayerInventoryUI.Data> {

    public static final PlayerInventoryUI FACTORY = new PlayerInventoryUI();

    public static void init() {
        GuiManager.registerFactory(FACTORY);
    }

    public static boolean isStaleClose(EntityPlayerMP player, int window) {
        return isEditor(player) && (window & 255) != player.openContainer.windowId;
    }

    public static boolean isEditor(EntityPlayer player) {
        return player.openContainer instanceof PlayerInventoryContainer;
    }

    @Override
    public String getFactoryName() {
        return "gqol_player_inventory";
    }

    @Override
    public ModularPanel createPanel(Data data, PanelSyncManager sync, UISettings settings) {
        settings.customContainer(() -> new PlayerInventoryContainer(data));
        settings.canInteractWith(
                player -> data.session == null || InventoryEditors.INSTANCE.valid(data.session));
        settings.getRecipeViewerSettings().enable();
        CardPanel panel = new CardPanel("gqol_player_inventory");
        panel.size(410, 320);
        panel.child(
                new UiWidgets.Label(() -> "GQOL · " + data.name, UiTheme.TEXT)
                        .pos(14, 6)
                        .widthRelOffset(1, -60)
                        .height(20));
        panel.child(
                new UiWidgets.Label(
                                () -> UiTheme.tr("editor." + (data.online ? "online" : "offline")),
                                UiTheme.MUTED)
                        .pos(14, 24)
                        .widthRelOffset(1, -60)
                        .height(18));
        panel.child(
                new UiWidgets.Action(
                                () -> "X", () -> UiTheme.tr("close"), () -> panel.closeIfOpen())
                        .right(12)
                        .top(9)
                        .size(24, 26));
        ListWidget<IWidget, ?> navigation = list(data, "tabs");
        navigation.pos(10, 52).widthRel(0.33f).heightRelOffset(1, -64);
        for (String tab : data.tabs) {
            String action = "tab_" + tab;
            sync.registerSyncedAction(
                    action,
                    true,
                    true,
                    buffer -> {
                        if (!sync.isClient() && InventoryEditors.INSTANCE.valid(data.session))
                            InventoryEditors.INSTANCE.queueTab(data.session, tab);
                    });
            navigation.child(
                    new UiWidgets.Action(
                                    () -> UiTheme.tr("editor.tab." + tab),
                                    () -> "",
                                    () -> sync.callSyncedAction(action))
                            .selected(() -> data.tab.equals(tab))
                            .height(26)
                            .widthRel(1));
        }
        panel.child(navigation);
        panel.child(
                new UiWidgets.Label(() -> UiTheme.tr("editor.tab." + data.tab), UiTheme.TEXT)
                        .leftRelAnchor(0.38f, 0)
                        .top(48)
                        .widthRel(0.55f)
                        .height(20));
        sync.registerSlotGroup(new SlotGroup("target", 9, 100, true).setAllowSorting(false));
        ListWidget<IWidget, ?> items = list(data, "slots_" + data.tab);
        items.leftRelAnchor(0.38f, 0).top(72).width(174).heightRelOffset(1, data.self ? -86 : -190);
        ParentWidget<?> grid =
                new ParentWidget<>().widthRel(1).height(Math.max(18, (data.size + 8) / 9 * 18));
        Supplier<PlayerInventorySection> section =
                () -> data.session == null ? data.dummy : data.session.section;
        for (int i = 0; i < data.size; i++) {
            final int logical = i;
            ModularSlot slot = new EditorSlot(section, i, data.getPlayer()).slotGroup("target");
            ItemSlot item =
                    new ItemSlot() {

                        @Override
                        public void buildTooltip(
                                ItemStack stack,
                                com.cleanroommc.modularui.screen.RichTooltip tooltip) {
                            super.buildTooltip(stack, tooltip);
                            tooltip.addLine(
                                    com.cleanroommc.modularui.api.drawable.IKey.str(
                                            SlotPresentation.name(data.tab, logical)));
                        }
                    };
            item.tooltip()
                    .tooltipBuilder(
                            t ->
                                    t.addLine(
                                            com.cleanroommc.modularui.api.drawable.IKey.str(
                                                    SlotPresentation.name(data.tab, logical))));
            grid.child(
                    item.slot(slot)
                            .pos(i % 9 * 18, i / 9 * 18)
                            .background(
                                    (context, x, y, w, h, theme) -> {
                                        UiTheme.rect(x, y, w, h, UiTheme.EDGE);
                                        UiTheme.rect(x + 1, y + 1, w - 2, h - 2, UiTheme.CANVAS);
                                        if (slot.getStack() == null)
                                            SlotPresentation.draw(data.tab, logical);
                                    }));
        }
        items.child(grid);
        panel.child(items);
        if (data.size == 0)
            panel.child(
                    new UiWidgets.Label(() -> UiTheme.tr("editor.empty"), UiTheme.MUTED)
                            .leftRelAnchor(0.38f, 0)
                            .top(88)
                            .widthRel(0.55f)
                            .height(20));
        if (!data.self) {
            panel.child(
                    new UiWidgets.Label(() -> UiTheme.tr("editor.yours"), UiTheme.MUTED)
                            .leftRelAnchor(0.38f, 0)
                            .bottom(94)
                            .widthRel(0.55f)
                            .height(20));
            sync.registerSlotGroup(new SlotGroup("viewer", 9, 0, true).setAllowSorting(false));
            PlayerInventorySection own =
                    new PlayerInventorySection("viewer", data.getPlayer().inventory, (a, b) -> {});
            for (int i = 0; i < 36; i++) {
                int position = i < 9 ? 27 + i : i - 9;
                panel.child(
                        new ItemSlot()
                                .slot(
                                        new EditorSlot(() -> own, i, data.getPlayer())
                                                .slotGroup("viewer"))
                                .leftRel(0.38f, position % 9 * 18, 0)
                                .bottom(66 - position / 9 * 18 + (i < 9 ? 0 : 4)));
            }
        }
        GenericSyncValue<NBTTagCompound, ?> equipment =
                GenericSyncValue.builder(NBTTagCompound.class)
                        .getter(() -> data.preview == null ? data.equipment : data.preview.get())
                        .setter(
                                value -> {
                                    if (data.session == null) data.equipment = value;
                                })
                        .serializer((buffer, value) -> ByteBufUtils.writeTag(buffer, value))
                        .deserializer(ByteBufUtils::readTag)
                        .copy(value -> (NBTTagCompound) value.copy())
                        .build();
        sync.syncValue("preview_equipment", equipment);
        com.cleanroommc.modularui.widget.Widget<?> portrait =
                data.getPlayer().worldObj.isRemote
                        ? createClientPortrait(data, equipment)
                        : new com.cleanroommc.modularui.widget.Widget<>();
        panel.child(
                portrait.leftRel(0.38f, 180, 0)
                        .top(72)
                        .widthRelOffset(0.62f, -190)
                        .heightRelOffset(1, -84));
        return panel;
    }

    @SideOnly(Side.CLIENT)
    private static com.cleanroommc.modularui.widget.Widget<?> createClientPortrait(
            Data data, GenericSyncValue<NBTTagCompound, ?> equipment) {
        PlayerPreview portrait = new PlayerPreview(data.skinProfile, equipment::getValue);
        data.cleanup.add(portrait::dispose);
        return portrait;
    }

    private static ListWidget<IWidget, ?> list(Data data, String part) {
        if (!data.getPlayer().worldObj.isRemote) return new ListWidget<>();
        RememberedList list = new RememberedList("player_editor." + data.target + "." + part);
        data.remember.add(list);
        return list;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public ModularScreen createScreen(Data data, ModularPanel panel) {
        return new ModularScreen(TeamEditor.MODID, panel) {

            @Override
            public void onResize(int width, int height) {
                int w = Math.min(440, width - 12),
                        h = Math.min(190 + (data.layoutSlots + 8) / 9 * 18, height - 12);
                panel.pos((width - w) / 2, (height - h) / 2).size(w, h);
                super.onResize(width, height);
            }

            @Override
            public void onClose() {
                for (RememberedList list : data.remember) list.remember();
                for (Runnable cleanup : data.cleanup) cleanup.run();
                UiMemory.save();
                super.onClose();
            }
        }.pausesGame(false);
    }

    @Override
    public void writeGuiData(Data data, PacketBuffer buffer) {
        buffer.writeLong(data.token);
        buffer.writeLong(data.target.getMostSignificantBits());
        buffer.writeLong(data.target.getLeastSignificantBits());
        ByteBufUtils.writeUTF8String(buffer, data.name);
        ByteBufUtils.writeUTF8String(buffer, data.tab);
        buffer.writeBoolean(data.online);
        buffer.writeBoolean(data.self);
        buffer.writeInt(data.size);
        buffer.writeInt(data.layoutSlots);
        buffer.writeInt(data.tabs.size());
        for (String tab : data.tabs) ByteBufUtils.writeUTF8String(buffer, tab);
        java.util.Collection<Property> textures = data.skinProfile.getProperties().get("textures");
        Property texture = textures.isEmpty() ? null : textures.iterator().next();
        buffer.writeBoolean(texture != null);
        if (texture != null) {
            ByteBufUtils.writeUTF8String(buffer, texture.getValue());
            ByteBufUtils.writeUTF8String(
                    buffer, texture.hasSignature() ? texture.getSignature() : "");
        }
    }

    @Override
    public Data readGuiData(EntityPlayer player, PacketBuffer buffer) {
        long token = buffer.readLong();
        UUID target = new UUID(buffer.readLong(), buffer.readLong());
        String name = ByteBufUtils.readUTF8String(buffer);
        String tab = ByteBufUtils.readUTF8String(buffer);
        boolean online = buffer.readBoolean(), self = buffer.readBoolean();
        int size = buffer.readInt(), layoutSlots = buffer.readInt(), count = buffer.readInt();
        if (size < 0
                || size > 512
                || layoutSlots < 36
                || layoutSlots > 512
                || count < 1
                || count > 32
                || name.length() > 64
                || tab.length() > 32)
            throw new IllegalArgumentException("Invalid player editor data");
        List<String> tabs = new ArrayList<>();
        for (int i = 0; i < count; i++) tabs.add(ByteBufUtils.readUTF8String(buffer));
        GameProfile skin = new GameProfile(target, name);
        if (buffer.readBoolean()) {
            String value = ByteBufUtils.readUTF8String(buffer),
                    signature = ByteBufUtils.readUTF8String(buffer);
            skin.getProperties()
                    .put(
                            "textures",
                            signature.isEmpty()
                                    ? new Property("textures", value)
                                    : new Property("textures", value, signature));
        }
        // Client packets cannot select arbitrary IInventory instances or replace the server's
        // metadata.
        if (player instanceof EntityPlayerMP)
            return new Data(InventoryEditors.INSTANCE.session((EntityPlayerMP) player, token));
        return new Data(player, token, skin, tab, online, self, size, layoutSlots, tabs);
    }

    static final class Data extends GuiData {

        final InventoryEditors.Session session;
        final long token;
        final UUID target;
        final String name, tab;
        final boolean online, self;
        final int size, layoutSlots;
        final List<String> tabs;
        final PlayerInventorySection dummy;
        final List<RememberedList> remember = new ArrayList<>();
        final List<Runnable> cleanup = new ArrayList<>();
        final GameProfile skinProfile;
        final PreviewEquipment preview;
        NBTTagCompound equipment = new NBTTagCompound();

        Data(InventoryEditors.Session session) {
            super(session.viewer);
            this.session = session;
            token = session.token;
            target = session.profile.getId();
            name = session.profile.getName();
            tab = session.tab;
            online = session.online != null;
            self = session.viewer == session.online;
            size = session.section.inventory.getSizeInventory();
            layoutSlots = session.layoutSlots;
            tabs = PlayerInventories.tabs();
            dummy = null;
            skinProfile =
                    session.online == null ? session.profile : session.online.getGameProfile();
            preview = new PreviewEquipment(session);
        }

        Data(
                EntityPlayer player,
                long token,
                GameProfile profile,
                String tab,
                boolean online,
                boolean self,
                int size,
                int layoutSlots,
                List<String> tabs) {
            super(player);
            session = null;
            this.token = token;
            this.target = profile.getId();
            this.name = profile.getName();
            skinProfile = profile;
            preview = null;
            this.tab = tab;
            this.online = online;
            this.self = self;
            this.size = size;
            this.layoutSlots = layoutSlots;
            this.tabs = tabs;
            dummy =
                    new PlayerInventorySection(
                            tab, new InventoryBasic("afinv", true, size), (a, b) -> {});
        }
    }

    private static final class EditorSlot extends ModularSlot {

        private final Supplier<PlayerInventorySection> section;
        private final int index;
        private final EntityPlayer actor;

        EditorSlot(Supplier<PlayerInventorySection> section, int index, EntityPlayer actor) {
            super(
                    new InvWrapper(section.get().inventory) {

                        @Override
                        public IInventory getInv() {
                            return section.get().inventory;
                        }
                    },
                    index);
            this.section = section;
            this.index = index;
            this.actor = actor;
        }

        private Slot nativeSlot() {
            return section.get().slot(index, actor);
        }

        @Override
        public boolean isItemValid(ItemStack stack) {
            Slot slot = nativeSlot();
            return stack != null && slot != null && slot.isItemValid(stack);
        }

        @Override
        public boolean canTakeStack(EntityPlayer player) {
            Slot slot = nativeSlot();
            return slot != null && slot.canTakeStack(player);
        }

        @Override
        public int getSlotStackLimit() {
            Slot slot = nativeSlot();
            return slot == null ? 0 : slot.getSlotStackLimit();
        }

        @Override
        public int getItemStackLimit(ItemStack stack) {
            // Native SlotItemHandler simulates by emptying a real slot. That fires equipment
            // callbacks.
            return Math.min(getSlotStackLimit(), stack.getMaxStackSize());
        }

        @Override
        public void onSlotChanged() {
            Slot slot = nativeSlot();
            if (slot != null) slot.onSlotChanged();
        }
    }
}
