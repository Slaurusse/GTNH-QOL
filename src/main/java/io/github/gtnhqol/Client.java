package io.github.gtnhqol;

import static io.github.gtnhqol.Settings.Flag.*;

import codechicken.nei.*;
import codechicken.nei.bookmark.BookmarkItem;
import codechicken.nei.guihook.GuiContainerManager;
import codechicken.nei.guihook.IContainerInputHandler;
import codechicken.nei.guihook.IContainerObjectHandler;
import codechicken.nei.recipe.AutoCraftingManager;
import codechicken.nei.recipe.GuiRecipe;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.relauncher.Side;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.command.*;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ContainerPlayer;
import net.minecraft.inventory.ContainerWorkbench;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentText;
import net.minecraft.world.World;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.client.event.*;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import org.apache.logging.log4j.*;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.util.*;

public final class Client implements IContainerInputHandler, IContainerObjectHandler {
    static final Logger LOG = LogManager.getLogger("GTNH QOL");
    static final Minecraft mc = Minecraft.getMinecraft();
    static final Storage store = new Storage();
    static final Panel panel = new Panel();
    static final Overlay overlay = new Overlay();
    static final CraftHint hint = new CraftHint();
    static final List<BookmarkItem> stock = new ArrayList<>();
    static Plan plan;
    static ActivePlan session;
    static World world;
    static boolean dirty, openOptions, ownedCraft;
    static GuiContainer queuedCraft;
    static CraftHold hold;
    static int tick;
    static ItemStack[] last;
    static Station station;

    enum Action {
        ENABLE("client.enable_disable"),
        MENU("client.settings"),
        IMPORT("client.import_from_nei"),
        PANEL("client.plan_in_inventory"),
        DIAGRAM("client.current_plan_diagram"),
        CRAFT("client.craft_with_nei"),
        HIDE("client.hide_all_hints"),
        FIND("client.highlight_storage"),
        REFRESH("client.repeat_search"),
        CLEAR("client.clear_plan"),
        FAVORITES("client.favorites"),
        CURSOR("client.free_cursor", Keyboard.KEY_RSHIFT),
        NEXT("client.next_step", Keyboard.KEY_UP),
        PREVIOUS("client.previous_step", Keyboard.KEY_DOWN);
        final String label;
        final KeyBinding key;

        Action(String label) {
            this(label, Keyboard.KEY_NONE);
        }

        Action(String label, int defaultKey) {
            this.label = label;
            key =
                    new KeyBinding(
                            "gtnhqol." + name().toLowerCase(Locale.ROOT),
                            defaultKey,
                            "gtnhqol.category");
        }
    }

    static void start() {
        Client instance = new Client();
        BaseLink.INSTANCE.start();
        for (Action a : Action.values()) ClientRegistry.registerKeyBinding(a.key);
        FMLCommonHandler.instance().bus().register(instance);
        MinecraftForge.EVENT_BUS.register(instance);
        codechicken.nei.api.API.registerNEIGuiHandler(
                new codechicken.nei.api.INEIGuiHandler() {
                    public VisiblityData modifyVisiblity(GuiContainer gui, VisiblityData v) {
                        if (ENABLED.on && panel.openFor(gui)) v.showBookmarkPanel = false;
                        return v;
                    }
                });
        GuiContainerManager.inputHandlers.addFirst(instance);
        GuiContainerManager.objectHandlers.addFirst(instance);
        GuiContainerManager.addDrawHandler(new SlotHighlights());
        ClientCommandHandler.instance.registerCommand(new LocalCommand());
    }

    static void changed(Settings.Flag flag) {
        hold = null;
        queuedCraft = null;
        if (flag == BRIDGE || flag == TRACK || flag == SEARCH) BaseLink.INSTANCE.reset();
        if (flag == ENABLED && !ENABLED.on) {
            clearPlan();
            reset();
            return;
        }
        if (flag == TRACK && !TRACK.on) store.clear();
        if (flag == VISIBLE && !VISIBLE.on) panel.close();
        if (flag == SEARCH
                || flag == CARDS
                || flag == OUTLINE
                || flag == ROUTE
                || flag == STEP_SEARCH
                || flag == STEP_CHESTS
                || flag == MOST_STOCK
                || flag == VISIBLE
                || flag == TRACK
                || flag == AUTOSEARCH) {
            overlay.clear();
            if (!Nearby.allowed() || (flag == AUTOSEARCH && !AUTOSEARCH.on)) store.nearby.clear();
        }
        if (flag == TRACK) last = null;
        if (flag == HIGH_TIER
                || flag == STEAM_ROUTE
                || flag == MACHINE_ROUTE
                || flag == BENCH_ROUTE) overlay.work.clear();
        if (flag == FAVORITE_RECIPES && plan != null) {
            stopCraft();
            plan.resetFavorites();
            // Re-evaluate the ordinary automatic choices after applying the new priority.
            if (!plan.frozen) plan.resetAuto(false);
            plan.favoriteGeneration = -1;
            recalc();
        }
        if (plan != null && (flag == AUTO || flag == TOOLS)) {
            if (flag == TOOLS) stopCraft();
            plan.resetAuto(flag == TOOLS);
            savePlan();
        }
        dirty = true;
    }

    static void message(String s) {
        if (mc.thePlayer != null)
            mc.thePlayer.addChatMessage(new ChatComponentText("§b[QOL] §r" + s));
    }

    static void fail(Throwable e) {
        LOG.warn("Client action failed", e);
        message(
                e instanceof IllegalArgumentException && e.getMessage() != null
                        ? e.getMessage()
                        : Lang.t("client.could_not_process_the_recipe_check"));
    }

    static void stopCraft() {
        hold = null;
        queuedCraft = null;
        if (ownedCraft && AutoCraftingManager.processing()) AutoCraftingManager.runProcessing(null);
        ownedCraft = false;
    }

    static void clearPlan() {
        ActivePlan current = session != null ? session : ActivePlan.current();
        if (current != null) current.forget();
        releasePlan();
    }

    static void releasePlan() {
        RecipeBoard.overlay = null;
        panel.book.stopEdit();
        hint.reset();
        stopCraft();
        panel.close();
        plan = null;
        stock.clear();
        last = null;
        station = null;
        dirty = false;
        store.clearAssignments();
        store.barrels.clear();
        store.nearby.clear();
        overlay.clear();
    }

    static void reset() {
        BlockPicker.cancel();
        BaseLink.INSTANCE.reset();
        releasePlan();
        session = null;
        store.clear();
        world = null;
    }

    static void savePlan() {
        if (session != null) session.save(plan);
    }

    static void activate(Plan next) {
        capture();
        if (VISIBLE.on) store.refreshBarrels();
        calculate(next);
        stopCraft();
        plan = next;
        panel.book.stopEdit();
        dirty = false;
        savePlan();
    }

    static void capture() {
        if (mc.thePlayer == null) return;
        Station live = Station.read(mc.thePlayer);
        ItemStack[] player = mc.thePlayer.inventory.mainInventory;
        ItemStack[] stacks =
                live == null ? withGrid(player, mc.thePlayer.openContainer) : live.combine(player);
        boolean sameContainer =
                live == null
                        ? station == null
                        : station != null && station.container == live.container;
        if (sameContainer && last != null && last.length == stacks.length) {
            int i = 0;
            while (i < stacks.length && ItemStack.areItemStacksEqual(last[i], stacks[i])) i++;
            if (i == stacks.length) return;
        }
        last = new ItemStack[stacks.length];
        station = live;
        if (station != null) {
            for (List<ItemStack> items : station.sides.values())
                for (ItemStack item : items)
                    if (item != null && item.stackSize > 0 && SteelTools.usable(item))
                        station.chestStock.add(BookmarkItem.of(-50, item.copy()));
            if (TRACK.on) store.observe(station);
        }
        stock.clear();
        Map<String, ItemStack> counts = new LinkedHashMap<>();
        for (int i = 0; i < stacks.length; i++) {
            ItemStack s = stacks[i];
            if (s == null || s.stackSize <= 0) continue;
            last[i] = s.copy();
            if (!SteelTools.usable(s)) continue;
            String key = Plan.key(s);
            if (counts.containsKey(key)) counts.get(key).stackSize += s.stackSize;
            else counts.put(key, s.copy());
        }
        for (ItemStack item : counts.values()) stock.add(BookmarkItem.of(-50, item));
        dirty = true;
    }

    static ItemStack[] withGrid(ItemStack[] player, Container container) {
        InventoryCrafting matrix = null;
        if (container instanceof ContainerPlayer)
            matrix = ((ContainerPlayer) container).craftMatrix;
        if (container instanceof ContainerWorkbench)
            matrix = ((ContainerWorkbench) container).craftMatrix;
        if (matrix == null) return player;
        ItemStack[] stock = Arrays.copyOf(player, player.length + matrix.getSizeInventory());
        for (int i = 0; i < matrix.getSizeInventory(); i++)
            stock[player.length + i] = matrix.getStackInSlot(i);
        return stock;
    }

    // Resolve saved branches locally before NEI's general recipe search. A newly
    // attached favorite can itself require a component from a different favorite.
    static void calculate(Plan p) {
        hint.reset();
        FavoriteRecipes.rebind(p);
        p.pausedPlates.clear();
        List<Storage.Box> loot = store.lootBoxes();
        for (int pass = 0; ; pass++) {
            List<BookmarkItem> held = PlanStock.combined(stock, loot, p.machines);
            p.update(held, store.available(p));
            if (p.machines.reconcile(p) && pass < 32) continue;
            PlanStock.pickup(p, stock, loot);
            store.assign(p);
            if (pass >= 32) return;
            if (!FavoriteRecipes.expand(p) && !p.pauseUnfundedPlates()) return;
        }
    }

    static void recalc() {
        capture();
        if (plan != null) {
            calculate(plan);
            savePlan();
        }
        dirty = false;
    }

    static void importGroup(GuiContainer gui) {
        if (gui == null) {
            message(Lang.t("client.open_a_crafting_table_or_your"));
            return;
        }
        capture();
        Plan next = Recipes.read(gui);
        activate(next);
        panel.open(gui);
        if (!VISIBLE.on) VISIBLE.toggle();
        message(
                next.source
                        + " · "
                        + next.visibleSteps.size()
                        + (" " + Lang.t("client.operations")));
    }

    static void craft(GuiContainer gui) {
        if (gui == null || (gui instanceof GuiRecipe && ((GuiRecipe<?>) gui).firstGui == null)) {
            message(Lang.t("client.open_your_inventory_or_a_crafting"));
            return;
        }
        if (!NEIClientConfig.autocraftingEnabled()) {
            message(Lang.t("client.enable_auto_crafting_in_nei_settings"));
            return;
        }
        if (AutoCraftingManager.processing()) {
            message(Lang.t("client.nei_is_already_crafting"));
            return;
        }
        if (mc.thePlayer.inventory.getItemStack() != null) {
            message(Lang.t("client.clear_your_cursor"));
            return;
        }
        if (hint.retrying(gui)) {
            queuedCraft = gui;
            message(Lang.t("client.nei_is_refreshing_recipes_craft_queued"));
            return;
        }
        if (plan == null) importGroup(gui);
        recalc();
        if (plan == null || plan.complete) {
            message(Lang.t("client.goal_already_reached"));
            return;
        }
        if (plan.checking && Recipes.expand(plan, stock)) recalc();
        if (plan.checking) {
            queuedCraft = gui;
            message(Lang.t("client.finding_recipes_crafting_will_start_in"));
            return;
        }
        queuedCraft = null;
        if (plan.toolNotice != null) {
            ToolNotice tool = plan.toolNotice;
            if (tool.pickup() || tool.recipe == null || tool.cost != null) message(tool.summary());
            if (tool.pickup()) return;
        }
        Plan.Step step = plan.requiredTool();
        if (step != null) {
            message((Lang.t("client.take") + " ") + SteelTools.role(step.output));
            return;
        }
        startCraft();
    }

    private static void startCraft() {
        if (hold != null) hold.started(last);
        AutoCraftingManager.runProcessing(plan.craftTrace());
        ownedCraft = true;
    }

    private static void pressCraft(GuiContainer gui, int key) {
        if (gui == null || !ownedCraft || !AutoCraftingManager.processing()) craft(gui);
        if (gui == null || plan == null || (!ownedCraft && queuedCraft != gui)) return;
        // NEI returns from its recipe viewer to the underlying container on launch.
        if (ownedCraft && gui instanceof GuiRecipe) gui = ((GuiRecipe<?>) gui).firstGui;
        if (gui == null || mc.currentScreen != gui) return;
        hold = new CraftHold(gui, plan, key, tick);
        if (ownedCraft) hold.started(last);
    }

    private static boolean stillHolding() {
        return hold.active(mc.currentScreen, plan, Keys.down(Action.CRAFT.key, hold.code))
                && org.lwjgl.opengl.Display.isActive()
                && !mc.thePlayer.isDead
                && hold.gui.inventorySlots == mc.thePlayer.openContainer
                && !RecipeBoard.covers(hold.gui)
                && !(panel.openFor(hold.gui) && panel.book.typing())
                && LayoutManager.getInputFocused() == null
                && NEIClientConfig.autocraftingEnabled()
                && (ownedCraft || !AutoCraftingManager.processing());
    }

    static void repeatSearch() {
        if (plan == null || plan.complete) {
            message(Lang.t("client.no_active_tasks_to_search_for"));
            return;
        }
        if (!Nearby.allowed()) {
            message(
                    Lang.t("client.enable_hints_storage_memory_and_search")
                            + (" " + Lang.t("client.routing")));
            return;
        }
        if (BaseLink.INSTANCE.full) {
            BaseLink.INSTANCE.refresh();
            message(Lang.t("client.base_refresh_requested"));
            return;
        }
        store.refreshBarrels();
        recalc();
        if (!FindItBridge.supported()) {
            message(Lang.t("client.local_stock_updated_findit_unavailable"));
            return;
        }
        int count = store.nearby.repeat();
        if (count == 0) message(Lang.t("client.no_missing_items_to_search_for"));
        else
            message(
                    (Lang.t("client.searching_again") + " ")
                            + count
                            + (" " + Lang.t("client.items"))
                            + (mc.currentScreen == null
                                    ? ""
                                    : (" " + Lang.t("client.close_inventory"))));
    }

    static boolean moveStep(int delta) {
        if (!ENABLED.on || plan == null || plan.complete || ownedCraft || plan.current() == null)
            return false;
        if (!plan.select(delta)) return true;
        // Switching the task explicitly supersedes a pinned location or a manual HUD lookup.
        BaseLink.INSTANCE.pin = null;
        store.nearby.focus = null;
        overlay.clear();
        recalc();
        overlay.work.tick(plan);
        return true;
    }

    static boolean stepKey(int key) {
        if (Keys.matches(Action.NEXT.key, key)) return moveStep(1);
        if (Keys.matches(Action.PREVIOUS.key, key)) return moveStep(-1);
        return false;
    }

    static boolean handle(int key, GuiContainer gui) {
        if (key == 0
                || mc.thePlayer == null
                || (gui != null && LayoutManager.getInputFocused() != null)) return false;
        for (Action a : Action.values()) {
            if (!Keys.matches(a.key, key)) continue;
            if (!ENABLED.on && a != Action.ENABLE && a != Action.MENU) return false;
            hold = null;
            try {
                switch (a) {
                    case NEXT:
                    case PREVIOUS:
                        return moveStep(a == Action.NEXT ? 1 : -1);
                    case ENABLE:
                        ENABLED.toggle();
                        message(ENABLED.on ? Lang.t("client.enabled") : Lang.t("client.disabled"));
                        break;
                    case MENU:
                        if (gui == null) openOptions = true;
                        else if (ENABLED.on) panel.options(gui);
                        else message(Lang.t("client.run_gqol_outside_your_inventory_to"));
                        break;
                    case IMPORT:
                        importGroup(gui);
                        break;
                    case FAVORITES:
                        if (gui == null)
                            message(Lang.t("client.open_your_inventory_to_load_favorites"));
                        else if (panel.openFor(gui) && panel.tab == Panel.Tab.FAVORITES)
                            panel.close();
                        else {
                            panel.open(gui);
                            panel.show(Panel.Tab.FAVORITES);
                        }
                        break;
                    case PANEL:
                        if (gui == null) {
                            message(Lang.t("client.open_your_inventory_to_view_the"));
                            break;
                        }
                        if (panel.openFor(gui)) panel.close();
                        else panel.open(gui);
                        break;
                    case DIAGRAM:
                        RecipeBoard.open(gui);
                        break;
                    case CRAFT:
                        pressCraft(gui, key);
                        break;
                    case HIDE:
                        VISIBLE.toggle();
                        message(
                                VISIBLE.on
                                        ? Lang.t("client.hints_enabled")
                                        : Lang.t("client.hints_hidden"));
                        break;
                    case FIND:
                        SEARCH.toggle();
                        message(
                                SEARCH.on
                                        ? Lang.t("client.search_enabled")
                                        : Lang.t("client.search_disabled"));
                        break;
                    case REFRESH:
                        repeatSearch();
                        break;
                    case CURSOR:
                        if (gui != null || !visible() || !HUD.on || mc.thePlayer.isDead)
                            return false;
                        mc.displayGuiScreen(new HudCursor());
                        break;
                    case CLEAR:
                        clearPlan();
                        message(Lang.t("client.plan_cleared"));
                        break;
                }
            } catch (RuntimeException | LinkageError ex) {
                fail(ex);
            }
            return true;
        }
        return false;
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        BlockPicker.tick();
        if (openOptions) {
            openOptions = false;
            if (mc.currentScreen == null) mc.displayGuiScreen(Options.reopen());
        }
        if (!ENABLED.on) return;
        if (world != mc.theWorld) {
            reset();
            world = mc.theWorld;
        }
        if (world == null || mc.thePlayer == null) return;
        if (panel.gui != mc.currentScreen) panel.close();
        if (RecipeBoard.overlay != null) {
            if (RecipeBoard.overlay.host != mc.currentScreen) RecipeBoard.overlay = null;
            else RecipeBoard.overlay.updateScreen();
        }
        if (ownedCraft && !AutoCraftingManager.processing()) {
            ownedCraft = false;
            if (hold != null) hold.finished(tick + 1);
            dirty = true;
        }
        ++tick;
        try {
            if (hold != null && !stillHolding()) hold = null;
            BaseLink.INSTANCE.tick();
            if (session == null) {
                session = ActivePlan.current();
                if (session != null) {
                    if (plan != null) savePlan();
                    else {
                        Plan restored = session.load();
                        if (restored != null) activate(restored);
                    }
                }
            }
            if (TRACK.on && store.tick()) dirty = true;
            if (queuedCraft != null
                    && (queuedCraft != mc.currentScreen
                            || mc.thePlayer.inventory.getItemStack() != null
                            || mc.thePlayer.isDead
                            || AutoCraftingManager.processing())) queuedCraft = null;
            if (store.nearby.focus != null && !visible()) store.nearby.focus.pause();
            if (plan == null) return;
            if (tick % 20 == 0 && plan.machines.expire()) dirty = true;
            if (ownedCraft) {
                overlay.work.clear();
                hint.tick();
                return;
            }
            if (hold != null
                    || tick % 5 == 0
                    || (station != null && station.container != mc.thePlayer.openContainer))
                capture();
            if (dirty) recalc();
            overlay.work.tick(plan);
            if (HUD.on && VISIBLE.on && !plan.complete) MachineIcon.prepare(plan);
            if (store.nearby.tick(plan)) store.refreshSearch();
            if (store.nearby.focus != null) store.nearby.focus.aim();
            if (tick % 3 == 0
                    && plan.checking
                    && !plan.complete
                    && (mc.currentScreen instanceof GuiContainer
                            || mc.currentScreen instanceof RecipeBoard)
                    && !AutoCraftingManager.processing()) {
                if (Recipes.expand(plan, stock)) recalc();
            }
            panel.finishRestore();
            if (queuedCraft != null
                    && (!plan.checking || plan.complete)
                    && !hint.retrying(queuedCraft)) {
                GuiContainer gui = queuedCraft;
                queuedCraft = null;
                if (mc.currentScreen == gui && !plan.complete) craft(gui);
            }
            hint.tick();
            if (hold != null
                    && !ownedCraft
                    && queuedCraft == null
                    && hold.next(tick, last, hint.ready(hold.gui))
                    && stillHolding()) startCraft();
        } catch (RuntimeException | LinkageError ex) {
            releasePlan();
            store.clear();
            fail(ex);
        }
    }

    @SubscribeEvent
    public void onKey(InputEvent.KeyInputEvent e) {
        if (mc.currentScreen == null && Keyboard.getEventKeyState() && !Keyboard.isRepeatEvent())
            handle(Keyboard.getEventKey(), null);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void selectBox(net.minecraftforge.client.event.MouseEvent e) {
        if (e.buttonstate && BlockPicker.click(e.button)) e.setCanceled(true);
    }

    @SubscribeEvent
    public void onMouse(InputEvent.MouseInputEvent e) {
        if (mc.currentScreen == null && Mouse.getEventButtonState())
            handle(Mouse.getEventButton() - 100, null);
    }

    @SubscribeEvent
    public void click(PlayerInteractEvent e) {
        if (ENABLED.on
                && TRACK.on
                && e.action == PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK
                && e.world.isRemote
                && e.entityPlayer == mc.thePlayer) store.clicked(e.x, e.y, e.z);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void beforeScreenChange(GuiOpenEvent e) {
        if (e.gui != null) BlockPicker.cancel();
        if (hold != null && e.gui != hold.gui) hold = null;
        hint.reset();
        if (e.gui != queuedCraft) queuedCraft = null;
        if (!ENABLED.on
                || !TRACK.on
                || mc.thePlayer == null
                || mc.theWorld == null
                || mc.theWorld != world
                || !(mc.currentScreen instanceof GuiContainer)) return;
        Container previous = ((GuiContainer) mc.currentScreen).inventorySlots;
        if (previous == null
                || previous == mc.thePlayer.inventoryContainer
                || (e.gui != null && previous == mc.thePlayer.openContainer)) return;
        try {
            Station fromStation = Station.read(previous, mc.thePlayer);
            if (fromStation != null) store.observe(fromStation);
            else if (!store.closing(previous, mc.thePlayer.inventory)) return;
            if (BaseLink.INSTANCE.full) BaseLink.INSTANCE.refresh();
            // Count transferred items on the next client tick even if the last
            // click only moved them from the cursor into a player slot.
            last = null;
            dirty = true;
            overlay.clear();
        } catch (RuntimeException | LinkageError error) {
            LOG.warn("Unable to refresh closing chest", error);
        }
    }

    @SubscribeEvent
    public void draw(GuiScreenEvent.DrawScreenEvent.Post e) {
        if (RecipeBoard.covers(e.gui)) {
            RecipeBoard.overlay.drawScreen(e.mouseX, e.mouseY, 0);
            return;
        }
        if (ENABLED.on && CRAFT_HINT.on && VISIBLE.on && e.gui instanceof GuiContainer)
            hint.draw((GuiContainer) e.gui);
        if (ENABLED.on && e.gui instanceof GuiContainer && panel.openFor((GuiContainer) e.gui)) {
            try {
                panel.draw(e.mouseX, e.mouseY);
            } catch (RuntimeException | LinkageError ex) {
                panel.close();
                fail(ex);
            }
        }
    }

    @SubscribeEvent
    public void hud(RenderGameOverlayEvent.Post e) {
        if (e.type != RenderGameOverlayEvent.ElementType.ALL) return;
        try {
            if (overlayVisible())
                overlay.draw(e.resolution.getScaledWidth(), e.resolution.getScaledHeight());
            BlockPicker.render(e.resolution.getScaledWidth(), e.resolution.getScaledHeight());
        } catch (RuntimeException | LinkageError ex) {
            VISIBLE.toggle();
            fail(ex);
        }
    }

    @SubscribeEvent
    public void render(RenderWorldLastEvent e) {
        if (!overlayVisible() || ((!SEARCH.on || !TRACK.on) && overlay.work.target() == null))
            return;
        try {
            overlay.world(e.partialTicks);
        } catch (RuntimeException | LinkageError ex) {
            SEARCH.toggle();
            fail(ex);
        }
    }

    static boolean visible() {
        return plan != null && overlayVisible();
    }

    static boolean overlayVisible() {
        return ENABLED.on
                && VISIBLE.on
                && (plan != null || BaseLink.INSTANCE.pin != null)
                && mc.thePlayer != null
                && mc.theWorld == world
                && !mc.gameSettings.hideGUI
                && (mc.currentScreen == null || mc.currentScreen instanceof HudCursor);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onTeamChat(ClientChatReceivedEvent e) {
        if (!ENABLED.on || e.message == null) return;
        e.message = Lang.chat(e.message);
        TeamChat search = BaseLink.INSTANCE.teamChat;
        if (search != null) e.message = search.localize(e.message);
    }

    @SubscribeEvent
    public void onChannels(FMLNetworkEvent.CustomPacketRegistrationEvent<?> e) {
        if (e.side == Side.CLIENT
                && e.registrations.contains(io.github.gtnhqol.bridge.Wire.CHANNEL))
            BaseLink.INSTANCE.advertised = "REGISTER".equals(e.operation) ? e.manager : null;
        if (e.side == Side.CLIENT && e.registrations.contains("findit"))
            FindItBridge.server = "REGISTER".equals(e.operation) ? e.manager : null;
    }

    @SubscribeEvent
    public void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent e) {
        if (e.manager == BaseLink.INSTANCE.advertised) BaseLink.INSTANCE.advertised = null;
        if (e.manager == FindItBridge.server) FindItBridge.server = null;
    }

    // Let NEI resolve the same stack for manual search, recipe and usage keys.
    public ItemStack getStackUnderMouse(GuiContainer gui, int x, int y) {
        if (RecipeBoard.covers(gui)) return null;
        return objectUnderMouse(gui, x, y) && !panel.book.typing() ? panel.stackAt(x, y) : null;
    }

    public boolean objectUnderMouse(GuiContainer gui, int x, int y) {
        if (RecipeBoard.covers(gui)) return true;
        return ENABLED.on && panel.openFor(gui) && panel.bounds().has(x, y);
    }

    public boolean shouldShowTooltip(GuiContainer gui) {
        return !objectUnderMouse(gui, panel.mx, panel.my);
    }

    public void guiTick(GuiContainer gui) {}

    public void refresh(GuiContainer gui) {}

    public void load(GuiContainer gui) {}

    @Override
    public boolean keyTyped(GuiContainer gui, char c, int code) {
        if (code == Keyboard.KEY_ESCAPE) hold = null;
        if (RecipeBoard.covers(gui)) {
            RecipeBoard.overlay.keyTyped(c, code);
            return true;
        }
        if (ENABLED.on && panel.openFor(gui) && panel.book.typing()) {
            try {
                panel.book.type(c, code);
            } catch (RuntimeException ex) {
                fail(ex);
            }
            return true;
        }
        if (Keyboard.isRepeatEvent()) return hold != null && code == hold.code;
        if (ENABLED.on
                && panel.openFor(gui)
                && code == Keyboard.KEY_ESCAPE
                && LayoutManager.getInputFocused() == null) {
            if (panel.tab != Panel.Tab.FAVORITES || !panel.book.back()) panel.close();
            return true;
        }
        return handle(code, gui);
    }

    @Override
    public boolean mouseClicked(GuiContainer gui, int x, int y, int button) {
        hold = null;
        queuedCraft = null;
        if (RecipeBoard.covers(gui)) {
            RecipeBoard.overlay.mouseClicked(x, y, button);
            return true;
        }
        if (ENABLED.on && panel.openFor(gui) && panel.bounds().has(x, y)) {
            try {
                panel.click(x, y, button);
            } catch (RuntimeException | LinkageError ex) {
                fail(ex);
            }
            return true;
        }
        if (panel.openFor(gui)) panel.book.blur();
        return button >= 2 && handle(button - 100, gui);
    }

    @Override
    public boolean mouseScrolled(GuiContainer gui, int x, int y, int change) {
        if (RecipeBoard.covers(gui)) {
            RecipeBoard.overlay.wheel(x, y, change);
            return true;
        }
        if (!ENABLED.on || !panel.openFor(gui) || !panel.bounds().has(x, y)) return false;
        panel.scroll(change);
        return true;
    }

    public void onKeyTyped(GuiContainer gui, char c, int code) {}

    public boolean lastKeyTyped(GuiContainer gui, char c, int code) {
        return false;
    }

    public void onMouseClicked(GuiContainer gui, int x, int y, int b) {}

    public void onMouseUp(GuiContainer gui, int x, int y, int b) {
        if (RecipeBoard.covers(gui)) {
            RecipeBoard.overlay.mouseMovedOrUp(x, y, b);
            return;
        }
        if (b != 0 || !ENABLED.on || !panel.openFor(gui) || panel.tab != Panel.Tab.FAVORITES)
            return;
        try {
            panel.book.drop(x, y);
        } catch (RuntimeException | LinkageError ex) {
            fail(ex);
        }
    }

    public void onMouseScrolled(GuiContainer gui, int x, int y, int d) {}

    public void onMouseDragged(GuiContainer gui, int x, int y, int b, long dt) {
        if (RecipeBoard.covers(gui)) RecipeBoard.overlay.mouseClickMove(x, y, b, dt);
    }

    static final class LocalCommand extends CommandBase {
        public String getCommandName() {
            return "gqol";
        }

        public String getCommandUsage(ICommandSender s) {
            return "/gqol [on|off|clear|hide|show|route|unload]";
        }

        public int getRequiredPermissionLevel() {
            return 0;
        }

        public void processCommand(ICommandSender s, String[] args) {
            String a = args.length == 0 ? "" : args[0];
            if (a.equals("on") || a.equals("off")) {
                if (ENABLED.on != a.equals("on")) ENABLED.toggle();
                message(ENABLED.on ? Lang.t("client.enabled") : Lang.t("client.disabled"));
            } else if (a.equals("unload")) {
                if (plan != null) {
                    plan.machines.clear();
                    dirty = true;
                    message(Lang.t("machine_load.reset"));
                }
            } else if (a.equals("route")) {
                message(overlay.work.status());
            } else if (a.equals("clear")) {
                clearPlan();
                message(Lang.t("client.current_plan_cleared"));
            } else if (a.equals("hide") || a.equals("show")) {
                if (VISIBLE.on != a.equals("show")) VISIBLE.toggle();
            } else openOptions = true;
        }
    }
}
