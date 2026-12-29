package io.github.gtnhqol;

import static io.github.gtnhqol.Draw.*;
import static io.github.gtnhqol.RecipeGraph.*;

import io.github.gtnhqol.editor.client.ui.Surface;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import java.util.*;

/** A read-only recipe board. A container stays open behind it, including its crafting slots. */
final class RecipeBoard extends GuiScreen {
    static RecipeBoard overlay;
    final GuiContainer host;
    RecipeGraph graph;
    static final int BAR = 31,
            FOOT = 20,
            TILE = 0xff1b2024,
            LINE = 0xff52545c,
            CYAN = 0xff57e5bf,
            AMBER = 0xffffd257,
            IN = 0xff8cbefe,
            OUT = 0xffffa45c,
            DARK = 0xff1a1c20;
    int left, scroll, mx, my;
    private boolean rail = true, fitOnDraw = true;
    boolean stages = true;
    private final Set<StageSummary.Group> foldedStages = new HashSet<>();

    private final Set<Port> traced = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Node> related = Collections.newSetFromMap(new IdentityHashMap<>());
    private Link overWire, movingBadge;
    private Blueprint movingNote;
    private Boolean groupingOverride;
    private final ArrowFlow exitArrow = new ArrowFlow();
    private net.minecraft.client.gui.GuiTextField filter;
    private final Set<Integer> folded = new HashSet<>();
    private int lines;
    private final ScrollHandle railBar = new ScrollHandle();
    double zoom = 1, panX, panY;
    Node selected;
    private Node hover, grab;
    private final Deque<Node> history = new ArrayDeque<>();
    private final Map<Port, Integer> branches = new IdentityHashMap<>();
    private int drag = -1, startX, startY;
    private double oldX, oldY;
    private boolean moved;
    private String tip;
    private final List<Panel.Hit> buttons = new ArrayList<>();

    RecipeBoard(Plan plan, GuiContainer host) {
        this.host = host;
        graph = new RecipeGraph(plan);
        graph.icons();
    }

    static boolean covers(GuiScreen gui) {
        return overlay != null && overlay.host == gui && Settings.Flag.ENABLED.on;
    }

    static void open(GuiContainer gui) {
        if (Client.plan == null) {
            Client.message(Lang.t("recipe_board.no_active_plan_import_a_recipe"));
            return;
        }
        RecipeBoard board = new RecipeBoard(Client.plan, gui);
        if (gui == null) Client.mc.displayGuiScreen(board);
        else {
            board.resize(gui.width, gui.height);
            overlay = board;
        }
    }

    void closeBoard() {
        if (host == null) {
            if (Client.mc.currentScreen == this) Client.mc.displayGuiScreen(null);
        } else if (overlay == this) overlay = null;
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void initGui() {
        resize(width, height);
    }

    void resize(int w, int h) {
        width = w;
        height = h;
        left = rail && w >= 520 ? View.clamp(w / 4, 164, 244) : 0;
        String query = filter == null ? "" : filter.getText();
        filter =
                new net.minecraft.client.gui.GuiTextField(
                        Client.mc.fontRenderer, 9, BAR + 24, Math.max(1, left - 20), 11);
        filter.setEnableBackgroundDrawing(false);
        filter.setText(query);
        filter.setTextColor(TEXT);
        fitAll();
        readableStart();
    }

    void toggleGrouping() {
        foldedStages.clear();
        scroll = 0;
        groupingOverride = !graph.grouped;
        graph.grouped = groupingOverride;
        graph.arrange();
        fitAll();
        readableStart();
    }

    private void readableStart() {
        if (graph.grouped) {
            if (zoom < .48) {
                zoom = Math.min(.59, Math.max(.49, (width - left - 38.0) / (Blueprint.PITCH * 2)));
                panX = left + 18;
                panY = BAR + 14;
            }
            return;
        }
        // Use the available height for the parallel rows. "Fit" still shows the entire chain.
        if (zoom >= .43 || graph.nodes.size() <= 6) return;
        int bottom = 0;
        for (Node n : graph.nodes) bottom = Math.max(bottom, n.y + n.height);
        zoom = Math.max(zoom, Math.min(.50, (height - BAR - FOOT - 32.0) / Math.max(1, bottom)));
        panX = left + 22;
        panY = cy() - bottom * zoom * .5;
    }

    @Override
    public void updateScreen() {
        if (!Settings.Flag.ENABLED.on
                || Client.plan != graph.plan
                || Client.mc.thePlayer == null
                || Client.mc.thePlayer.isDead) {
            closeBoard();
            return;
        }
        try {
            if (graph.outdated()) {
                graph = new RecipeGraph(Client.plan);
                if (groupingOverride != null && graph.grouped != groupingOverride) {
                    graph.grouped = groupingOverride;
                    graph.arrange();
                }
                foldedStages.clear();
                history.clear();
                branches.clear();
                selected = null;
                grab = null;
                movingBadge = null;
                movingNote = null;
                drag = -1;
                fitAll();
                readableStart();
            }
            graph.refresh();
            graph.icons();
        } catch (RuntimeException | LinkageError ex) {
            closeBoard();
            Client.fail(ex);
        }
    }

    double worldX(int x) {
        return (x - panX) / zoom;
    }

    double worldY(int y) {
        return (y - panY) / zoom;
    }

    int screenX(int x) {
        return (int) Math.round(panX + x * zoom);
    }

    int screenY(int y) {
        return (int) Math.round(panY + y * zoom);
    }

    int cx() {
        return (left + width) / 2;
    }

    int cy() {
        return (BAR + height - FOOT) / 2;
    }

    void fitAll() {
        zoomStart = 0;
        int x0 = Integer.MAX_VALUE,
                y0 = Integer.MAX_VALUE,
                x1 = Integer.MIN_VALUE,
                y1 = Integer.MIN_VALUE;
        for (Blueprint note : graph.notes) {
            x0 = Math.min(x0, note.x);
            y0 = Math.min(y0, note.y);
            x1 = Math.max(x1, note.x + note.w);
            y1 = Math.max(y1, note.y + note.h);
        }
        for (Node n : graph.nodes) {
            x0 = Math.min(x0, n.x);
            y0 = Math.min(y0, n.y);
            x1 = Math.max(x1, n.x + WIDTH);
            y1 = Math.max(y1, n.y + n.height);
        }

        zoom =
                Math.min(
                        1.25,
                        Math.min(
                                (double) Math.max(1, width - left - 38) / (x1 - x0),
                                (double) Math.max(1, height - BAR - FOOT - 38) / (y1 - y0)));
        panX = cx() - (x0 + x1) * zoom / 2;
        panY = cy() - (y0 + y1) * zoom / 2;
        fitOnDraw = false;
    }

    // A fifth of an octave per notch. The anchor stays on the same recipe while zoom eases.
    private static final double STEP = Math.pow(2, 0.2);
    private long zoomStart;
    private double anchorX, anchorY, startZoom, targetZoom;
    private int pivotX, pivotY;

    void animate(long now) {
        if (zoomStart == 0) return;
        double t = Math.min(1, Math.max(0, (now - zoomStart) / 125000000.0));
        zoom = targetZoom + (startZoom - targetZoom) * Math.pow(1 - t, 3);
        panX = pivotX - anchorX * zoom;
        panY = pivotY - anchorY * zoom;
        if (t >= 1) zoomStart = 0;
    }

    private void zoomStep(int x, int y, int steps) {
        if (drag >= 0) return;
        long now = System.nanoTime();
        animate(now);
        double base = zoomStart == 0 ? zoom : targetZoom;
        targetZoom =
                steps == 0
                        ? 1
                        : Math.min(
                                2,
                                Math.max(Math.min(base, 1.0 / 16), base * Math.pow(STEP, steps)));
        anchorX = worldX(x);
        anchorY = worldY(y);
        pivotX = x;
        pivotY = y;
        startZoom = zoom;
        zoomStart = now;
    }

    void focus(Node n, boolean remember) {
        if (n == null) return;
        zoomStart = 0;
        if (remember && selected != null && n != selected) history.push(selected);
        selected = n;
        zoom = Math.max(Math.min(1.15, (width - left - 20.0) / WIDTH), zoom);
        panX = cx() - (n.x + WIDTH / 2.0) * zoom;
        panY = cy() - (n.y + n.height / 2.0 - (n.note == null ? 0 : Blueprint.HEADER / 2)) * zoom;
        scroll = 0;
    }

    private void back() {
        if (history.isEmpty()) {
            selected = null;
            fitAll();
        } else focus(history.pop(), false);
    }

    Node at(int x, int y) {
        if (x < left || y < BAR || y >= height - FOOT) return null;
        double u = worldX(x), v = worldY(y);
        for (int i = graph.nodes.size() - 1; i >= 0; i--) {
            Node n = graph.nodes.get(i);
            if (u >= n.x - 16 && u < n.x + WIDTH + 5 && v >= n.y && v < n.y + n.height) return n;
        }
        return null;
    }

    Port port(Node n, int x, int y) {
        if (n == null) return null;
        double dx = worldX(x) - n.x, dy = worldY(y) - n.y - TOP;
        if (dy < 0 || dx >= RAIL && dx < WIDTH - RAIL) return null;
        List<Port> ports = dx < RAIL ? n.inputs : n.outputs;
        int i = (int) (dy / ROW);
        return i < ports.size() ? ports.get(i) : null;
    }

    void follow(Node n, Port p) {
        if (p == null || p.links.isEmpty()) {
            focus(n, true);
            return;
        }
        history.push(n);
        int i = branches.getOrDefault(p, 0);
        branches.put(p, (i + 1) % p.links.size());
        focus(p.links.get(i), false);
    }

    int visibleRows() {
        return Math.max(1, (height - FOOT - BAR - 67) / 16);
    }

    int maxScroll() {
        return Math.max(0, lines - visibleRows());
    }

    void wheel(int x, int y, int delta) {
        if (delta == 0 || railBar.active()) return;
        int dir = Integer.signum(delta);
        if (x < left) {
            scroll = View.clamp(scroll - dir * 2, 0, maxScroll());
            return;
        }
        if (isShiftKeyDown() || isCtrlKeyDown()) zoomStart = 0;
        if (isShiftKeyDown()) panY += 44 * dir;
        else if (isCtrlKeyDown()) panX += 44 * dir;
        else zoomStep(x, y, dir);
    }

    @Override
    public void handleMouseInput() {
        int amount = Mouse.getEventDWheel();
        if (amount != 0)
            wheel(
                    Mouse.getEventX() * width / mc.displayWidth,
                    height - Mouse.getEventY() * height / mc.displayHeight - 1,
                    amount);
        super.handleMouseInput();
    }

    @Override
    protected void keyTyped(char c, int code) {
        if (left > 0 && filter.isFocused()) {
            if (code == Keyboard.KEY_ESCAPE || code == Keyboard.KEY_RETURN) {
                filter.setFocused(false);
                return;
            }
            if (filter.textboxKeyTyped(c, code)) scroll = 0;
            return;
        }
        if (!Keyboard.isRepeatEvent() && Client.stepKey(code)) {
            graph.refresh();
            focus(current(), true);
            return;
        }
        if (!Keyboard.isRepeatEvent()
                && (code == Keyboard.KEY_ESCAPE
                        || Keys.matches(Client.Action.DIAGRAM.key, code)
                        || Keys.matches(Client.mc.gameSettings.keyBindInventory, code))) {
            closeBoard();
            return;
        }
        switch (code) {
            case Keyboard.KEY_BACK:
                back();
                break;
            case Keyboard.KEY_PRIOR:
            case Keyboard.KEY_EQUALS:
            case Keyboard.KEY_ADD:
                zoomStep(cx(), cy(), 1);
                break;
            case Keyboard.KEY_NEXT:
            case Keyboard.KEY_MINUS:
            case Keyboard.KEY_SUBTRACT:
                zoomStep(cx(), cy(), -1);
                break;
            case Keyboard.KEY_0:
            case Keyboard.KEY_NUMPAD0:
                fitAll();
                break;
            case Keyboard.KEY_LEFT:
                panX += 38;
                break;
            case Keyboard.KEY_RIGHT:
                panX -= 38;
                break;
            case Keyboard.KEY_UP:
                panY += 38;
                break;
            case Keyboard.KEY_DOWN:
                panY -= 38;
                break;
            case Keyboard.KEY_SPACE:
                focus(graph.goal, true);
                break;
        }
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (button == 0 && left > 0 && railBar.press(x, y)) {
            scroll = railBar.move(y);
            filter.setFocused(false);
            return;
        }
        if (Keys.matches(Client.Action.DIAGRAM.key, button - 100)) {
            closeBoard();
            return;
        }
        if (left > 0 && filter != null) {
            filter.mouseClicked(x, y, button);
            if (x < left && y >= BAR + 19 && y < BAR + 38) {
                if (button == 1) {
                    filter.setText("");
                    scroll = 0;
                }
                filter.setFocused(true);
                return;
            }
        }
        if (button == 1) {
            Link wire = wireAt(x, y);
            if (wire != null && wire.path.pinned() && wire.path.onBadge(worldX(x), worldY(y))) {
                wire.path.reset();
                graph.connect();
                return;
            }
            back();
            return;
        }
        if (button == 0)
            for (Panel.Hit hit : buttons)
                if (hit.rect.has(x, y)) {
                    hit.action.run();
                    return;
                }
        if (button != 0 && button != 2 || x < left || y < BAR || y >= height - FOOT) return;
        zoomStart = 0;
        drag = button;
        startX = x;
        startY = y;
        moved = false;
        grab = button == 0 ? at(x, y) : null;
        if (button == 0)
            for (Blueprint note : graph.notes) {
                if (note.header(worldX(x), worldY(y)) || (grab != null && grab.note == note)) {
                    movingNote = note;
                    oldX = note.x;
                    oldY = note.y;
                    return;
                }
            }
        Link wire = button == 0 && grab == null ? wireAt(x, y) : null;
        movingBadge =
                wire != null && !wire.path.vertical && wire.path.onBadge(worldX(x), worldY(y))
                        ? wire
                        : null;
        if (movingBadge != null) {
            oldX = movingBadge.path.midX;
            oldY = movingBadge.path.midY;
            return;
        }
        oldX = grab == null ? panX : grab.x;
        oldY = grab == null ? panY : grab.y;
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long time) {
        if (button == 0 && railBar.active()) {
            scroll = railBar.move(y);
            return;
        }
        if (drag < 0 || drag != button) return;
        int dx = x - startX, dy = y - startY;
        if (!moved && Math.abs(dx) + Math.abs(dy) < 3) return;
        moved = true;
        if (movingNote != null) {
            int top = (int) Math.round(oldY + dy / zoom);
            int i = movingNote.index - 1;
            if (i > 0) {
                Blueprint previous = graph.notes.get(i - 1);
                top = Math.max(top, previous.y + previous.h + 64);
            }
            if (i + 1 < graph.notes.size())
                top = Math.min(top, graph.notes.get(i + 1).y - movingNote.h - 64);
            movingNote.move((int) Math.round(oldX + dx / zoom), top);
            graph.connect();
        } else if (movingBadge != null) {
            ArrowFlow path = movingBadge.path;
            int previousX = path.midX, previousY = path.midY;
            boolean manual = path.pinned();
            path.pin((int) Math.round(oldX + dx / zoom), (int) Math.round(oldY + dy / zoom));
            graph.connect();
            if (!path.badge || path.shortcut) {
                if (manual) path.pin(previousX, previousY);
                else path.reset();
                graph.connect();
            }
        } else if (grab == null) {
            panX = oldX + dx;
            panY = oldY + dy;
        } else {
            grab.x = (int) Math.round(oldX + dx / zoom);
            grab.y = (int) Math.round(oldY + dy / zoom);
            if (!isShiftKeyDown()) {
                int snap = (int) Math.ceil(6 / zoom);
                for (Link l : graph.wires) {
                    if (l.from != grab && l.to != grab) continue;
                    int move =
                            (l.to.portY(l.input) - l.from.portY(l.output))
                                    * (l.from == grab ? 1 : -1);
                    if (Math.abs(move) < Math.abs(snap)) snap = move;
                }
                if (Math.abs(snap) < Math.ceil(6 / zoom)) grab.y += snap;
            }
            graph.connect();
        }
    }

    @Override
    protected void mouseMovedOrUp(int x, int y, int button) {
        if (button == 0 && railBar.active()) {
            scroll = railBar.move(y);
            railBar.release();
            return;
        }
        if (drag < 0 || button != drag) return;
        mouseClickMove(x, y, button, 0);
        if (!moved && button == 0) {
            if (grab != null) follow(grab, port(grab, startX, startY));
            else if (movingNote != null) focus(movingNote.cards.get(0), true);
            else {
                // A draw between press and release suppresses hover while dragging.
                Link link = wireAt(startX, startY);
                if (link == null) selected = null;
                else {
                    history.push(link.path.shortcut ? link.to : link.from);
                    focus(link.path.shortcut ? link.from : link.to, false);
                }
            }
        }
        drag = -1;
        grab = null;
        movingBadge = null;
        movingNote = null;
    }

    @Override
    public void drawScreen(int x, int y, float partial) {
        if (host != null && (host.width != width || host.height != height))
            resize(host.width, host.height);
        if (fitOnDraw) resize(width, height);
        animate(System.nanoTime());
        mx = x;
        my = y;
        tip = null;
        buttons.clear();
        // NEI may consume a drag before the container's drag callback.
        if (drag >= 0 && Mouse.isButtonDown(drag)) mouseClickMove(mx, my, drag, 0);
        if (railBar.active()) {
            if (Mouse.isButtonDown(0)) scroll = railBar.move(my);
            else railBar.release();
        }
        hover = at(x, y);
        begin();
        try {
            GL11.glTranslatef(0, 0, 320);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            rect(0, 0, width, height, host == null ? 0xe5101114 : 0xff101316);
            dots();
            GL11.glPushMatrix();
            try {
                GL11.glTranslated(panX, panY, 0);
                GL11.glScaled(zoom, zoom, 1);
                for (Blueprint note : graph.notes) drawNote(note);
                drawLinks();
                for (Blueprint note : graph.notes) for (Node n : note.cards) outlets(n);
                for (Node n : graph.nodes) {
                    if (screenX(n.x + WIDTH) < left
                            || screenX(n.x) > width
                            || screenY(n.y + n.height) < BAR
                            || screenY(n.y) > height - FOOT) continue;
                    drawNode(n);
                }
            } finally {
                GL11.glPopMatrix();
            }
            if (left > 0) rail();
            toolbar();
            tooltip();
        } catch (RuntimeException | LinkageError ex) {
            closeBoard();
            Client.fail(ex);
        } finally {
            end();
        }
    }

    private void dots() {
        double step = zoom * 20;
        while (step < 12) step *= 2;
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(.155f, .165f, .185f, 1);
        GL11.glBegin(GL11.GL_QUADS);
        for (double x = panX % step; x < width; x += step)
            for (double y = panY % step; y < height; y += step) {
                int a = (int) Math.round(x), b = (int) Math.round(y);
                GL11.glVertex2i(a, b);
                GL11.glVertex2i(a, b + 1);
                GL11.glVertex2i(a + 1, b + 1);
                GL11.glVertex2i(a + 1, b);
            }
        GL11.glEnd();
        GL11.glColor4f(1, 1, 1, 1);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
    }

    private Node current() {
        Plan.Step step = graph.plan.current();
        if (step == null) return null;
        return step.material == null ? graph.byId.get(step.id) : graph.uses.get(step.material);
    }

    private Link wireAt(int x, int y) {
        if (x < left || y < BAR || y >= height - FOOT) return null;
        double nearest = Math.max(6, 4 / zoom);
        Link found = null;
        for (Link link : graph.wires) {
            double d = link.path.distance(link, worldX(x), worldY(y));
            if (d < nearest) {
                nearest = d;
                found = link;
            }
        }
        return found;
    }

    private void drawNote(Blueprint note) {
        int x = note.x, y = note.y, w = note.w, h = note.h;
        if (screenX(x + w) < left
                || screenX(x) > width
                || screenY(y + h) < BAR
                || screenY(y) > height - FOOT) return;
        int dark = 0xff12151a + ((note.ink & 0x00f0f0f0) >>> 4);
        boolean over =
                mx >= left
                        && my >= BAR
                        && my < height - FOOT
                        && note.header(worldX(mx), worldY(my));
        int ink = over || movingNote == note ? 0xfff3f6f7 : note.ink;
        rect(x + 5, y + 7, w, h, 0x8804090b);
        box(x, y, w, h, dark, ink);
        Surface.round(x, y, w, 45, 6, ink);
        rect(x, y + 36, w, 9, ink);
        // Long, single-row categories retain their identity while panning horizontally.
        x = View.clamp((int) Math.ceil(worldX(left)), x, x + w - 306 - note.items.size() * 92);
        box(x + 9, y + 7, 42, 31, dark, dark);
        String idx = note.index < 10 ? "0" + note.index : Integer.toString(note.index);
        scaled(idx, x + 18, y + 13, 31, ink, 1.9, false);
        scaled(note.name, x + 63, y + 11, 220, 0xff121a22, 2.25, false);
        if (over)
            tip =
                    note.name
                            + ("   " + Lang.t("recipe_board.recipes") + " ")
                            + note.cards.size()
                            + ("   " + Lang.t("recipe_board.drag_to_move_the_group"));
        int offset = x + 292;
        for (Map.Entry<String, Long> e : note.totals.entrySet()) {
            if (screenX(offset) > width) break;
            if (screenX(offset + 88) >= left) {
                Port p = note.items.get(e.getKey());
                box(offset, y + 5, 87, 35, dark, dark);
                icon(p.stack, offset + 4, y + 4, 32);
                String amount = "×" + number(e.getValue());
                scaled(
                        amount,
                        offset + 37,
                        y + 12,
                        48,
                        TEXT,
                        Math.min(1.95, 47.0 / Draw.width(amount)),
                        false);
                if (over && worldX(mx) >= offset && worldX(mx) < offset + 87)
                    tip = (Lang.t("recipe_board.output") + "   ") + p.name + " ×" + e.getValue();
            }
            offset += 92;
        }
    }

    // Paired step numbers replace long lines through other categories.
    private void outlets(Node n) {
        int x = n.x + WIDTH + 33;
        if (screenX(x + 79) < left
                || screenX(x - 33) > width
                || screenY(n.y + n.height) < BAR
                || screenY(n.y) > height - FOOT) return;
        for (int i = 0; i < n.outputs.size(); i++) {
            Port port = n.outputs.get(i);
            int count = 0;
            boolean direct = false;
            for (Link l : n.consumers)
                if (l.output == i) {
                    if (l.path.shortcut) count++;
                    else if (!l.path.vertical) direct = true;
                }
            if (count == 0 || direct) continue;
            int pick = branches.getOrDefault(port, 0) % count;
            int k = 0;
            for (Link l : n.consumers)
                if (l.output == i && l.path.shortcut && k++ == pick) {
                    int y = n.portY(i);
                    boolean lit = traced.contains(port), dim = !traced.isEmpty() && !lit;
                    int color = dim ? 0xff63737c : 0xff000000 | port.tint;
                    int x0 = Math.max(left, screenX(x - 29)), x1 = Math.min(width, screenX(x + 79));
                    int y0 = Math.max(BAR, screenY(y - 16)),
                            y1 = Math.min(height - FOOT, screenY(y + 16));
                    final int next = (pick + 1) % count;
                    boolean over =
                            x0 < x1
                                    && y0 < y1
                                    && hit(
                                            x0,
                                            y0,
                                            x1 - x0,
                                            y1 - y0,
                                            () -> {
                                                branches.put(port, next);
                                                history.push(n);
                                                focus(l.to, false);
                                            });
                    ArrowFlow.begin();
                    try {
                        exitArrow.shortcut = true;
                        exitArrow.x1 = x;
                        exitArrow.y1 = y;
                        exitArrow.paint(l, lit || over, dim && !over, zoom);
                    } finally {
                        ArrowFlow.end();
                    }
                    box(x, y - 16, 79, 32, lit || over ? 0xff253543 : 0xff13191e, color);
                    icon(l.to.outputs.get(0).stack, x + 3, y - 13, 26);
                    String index = "#" + l.to.number;
                    scaled(
                            index,
                            x + 32,
                            y - (count > 1 ? 14 : 9),
                            45,
                            color,
                            Math.min(1.7, 44.0 / Draw.width(index)),
                            false);
                    if (count > 1)
                        scaled((pick + 1) + "/" + count, x + 33, y + 1, 43, TEXT, 1.3, false);
                    if (over)
                        tip =
                                port.name
                                        + " ×"
                                        + l.to.inputs.get(l.input).amount
                                        + "   →   "
                                        + l.to.note.name
                                        + "   ·   "
                                        + l.to.recipe.stationName()
                                        + ("   " + Lang.t("recipe_board.click_for_step") + " ")
                                        + l.to.number;
                    break;
                }
        }
    }

    private void drawLinks() {
        traced.clear();
        related.clear();
        overWire = hover == null && drag < 0 ? wireAt(mx, my) : null;
        if (overWire != null) {
            Port p = overWire.to.inputs.get(overWire.input);
            tip =
                    p.name
                            + " ×"
                            + p.amount
                            + "   →   "
                            + overWire.to.outputs.get(0).name
                            + (overWire.path.shortcut
                                    ? ("  " + Lang.t("recipe_board.click_for_step_link") + " ")
                                            + overWire.from.number
                                    : overWire.path.badge && !overWire.path.vertical
                                            ? ("  "
                                                    + Lang.t(
                                                            "recipe_board.drag_label_right_click_to_reset"))
                                            : "");
        }
        Node focus = hover == null ? selected : hover;
        Port port = port(hover, mx, my);
        for (Link l : graph.wires) {
            Port first = l.from.outputs.get(l.output), last = l.to.inputs.get(l.input);
            if (overWire != null
                    ? overWire == l
                    : (focus == l.from || focus == l.to)
                            && (port == null || port == first || port == last)) {
                traced.add(first);
                traced.add(last);
                related.add(l.from);
                related.add(l.to);
            }
        }
        ArrowFlow.begin();
        try {
            for (int pass = 0; pass < 2; pass++)
                for (Link l : graph.wires) {
                    boolean lit = traced.contains(l.to.inputs.get(l.input));
                    if (lit != (pass == 1)) continue;
                    l.path.paint(l, lit, !traced.isEmpty() && !lit, zoom);
                }
        } finally {
            ArrowFlow.end();
        }
        for (Link l : graph.wires) {
            ArrowFlow path = l.path;
            boolean jump = path.shortcut;
            if (!jump && !path.badge) continue;
            int w = jump ? 79 : 68;
            int x = jump ? path.x1 - 110 : path.midX - w / 2;
            int y = (jump ? path.y1 : path.midY) - 16;
            if (screenX(x + w) < left
                    || screenX(x) > width
                    || screenY(y + 32) < BAR
                    || screenY(y) > height - FOOT) continue;
            Port p = l.to.inputs.get(l.input);
            int ink = 0xff000000 | p.tint;
            boolean lit = traced.contains(p);
            if (!traced.isEmpty() && !lit) ink = 0xff63737c;
            box(x, y, w, 32, lit ? 0xff253543 : 0xff13191e, ink);
            icon(p.stack, x + 3, y + 3, 26);
            String qty = "×" + number(p.amount);
            if (jump) {
                scaled("#" + l.from.number, x + 32, y + 2, w - 34, ink, 1.42, false);
                scaled(
                        qty,
                        x + 32,
                        y + 17,
                        w - 34,
                        TEXT,
                        Math.min(1.46, 43.0 / Draw.width(qty)),
                        false);
            } else {
                scaled(
                        qty,
                        x + 31,
                        y + 9,
                        w - 33,
                        ink,
                        Math.min(1.64, 34.0 / Draw.width(qty)),
                        false);
            }
        }
    }

    private void scaled(
            String label, int x, int y, int max, int ink, double factor, boolean alignRight) {
        GL11.glPushMatrix();
        try {
            GL11.glTranslated(x, y, 0);
            GL11.glScaled(factor, factor, 1);
            String s = clip(label, (int) (max / factor));
            text(s, alignRight ? -Draw.width(s) : 0, 0, ink);
        } finally {
            GL11.glPopMatrix();
        }
    }

    private void icon(ItemStack item, int x, int y, int size) {
        if (item == null) return;
        GL11.glPushMatrix();
        try {
            GL11.glTranslated(x, y, 0);
            GL11.glScaled(size / 16.0, size / 16.0, 1);
            item(item, 0, 0);
        } finally {
            GL11.glPopMatrix();
        }
    }

    private static void box(int x, int y, int w, int h, int fill, int edge) {
        Surface.box(x, y, w, h, Math.min(6, h / 5), fill, edge);
    }

    private void drawNode(Node n) {
        int x = n.x, y = n.y, h = n.height;
        MachineIcon machine = graph.plan.icons.getOrDefault(n.recipe.id, MachineIcon.NONE);
        boolean hot = hover == n, linked = related.contains(n);
        int ring = hot || linked ? AMBER : selected == n ? CYAN : 0xff414449;
        rect(x + 4, y + 6, WIDTH, h, 0x99050709);
        box(x - 2, y - 2, WIDTH + 4, h + 4, ring, 0xff0a0c0e);
        Surface.round(x, y, WIDTH, h, 6, TILE);
        String title = n.recipe.stationName();
        String product = n.outputs.get(0).name;
        if (hot)
            tip =
                    machine.prefix()
                            + title
                            + "   ·   "
                            + product
                            + " ×"
                            + n.recipe.want
                            + (n.fromFavorite ? ("  " + Lang.t("panel.favorite")) : "");
        boolean small = zoom < .51;
        int b = y + h - 19;
        box(x, y, WIDTH, 49, 0xff1a1b1f, 0xff101115);
        box(x + 5, y + 4, 42, 24, 0xff252d33, LINE);
        String identity = "#" + n.number;
        double idScale = Math.min(1.63, 38.0 / Math.max(1, Draw.width(identity)));
        scaled(
                identity,
                x + 26 - (int) (Draw.width(identity) * idScale / 2),
                y + 9,
                39,
                TEXT,
                idScale,
                false);
        String voltage = machine.prefix().replace(" · ", "");
        String tag =
                !voltage.isEmpty()
                        ? voltage
                        : n.target
                                ? Lang.t("recipe_board.goal")
                                : Recipes.grid(n.recipe.id) ? "NEI" : "×" + number(n.recipe.runs);
        int badge =
                !voltage.isEmpty()
                        ? (machine.tier == 1
                                ? 0xff00a200
                                : machine.tier == 2 ? 0xffa2580e : 0xff71509b)
                        : n.target ? 0xff965025 : 0xff3f4752;
        box(x + 267, y + 5, 47, 22, badge, 0xff101114);
        rect(x + 268, y + 6, 45, 2, 0x70ffffff);
        scaled(tag, x + 290 - (int) (Draw.width(tag) * .76), y + 10, 43, TEXT, 1.52, false);
        scaled(
                product,
                x + 53,
                y + (small ? 6 : 9),
                208,
                TEXT,
                small ? 2.36 : Math.min(1.86, Math.max(1.2, 1.06 / zoom)),
                false);
        scaled(title, x + 8, y + 30, WIDTH - 16, 0xffa5d6e5, small ? 1.77 : 1.55, false);
        int wellH = h - TOP - 24, midX = x + WIDTH / 2, midY = y + TOP + wellH / 2;
        box(x + 120, y + TOP, 80, wellH, 0xff191b1e, 0xff101114);
        rect(x + 121, y + TOP + wellH - 2, 78, 1, LINE);
        rect(x + 121, y + TOP + 1, 78, 2, 0xff131417);
        if (machine.stack != null) icon(machine.stack, midX - 32, midY - 48, 64);
        else scaled("NEI", midX - 19, midY - 30, 55, DIM, 2, false);
        String times = "×" + number(n.recipe.runs);
        double size = Math.min(1.95, 69.0 / Math.max(1, Draw.width(times)));
        scaled(
                times,
                midX - (int) (Draw.width(times) * size / 2),
                midY + 20,
                70,
                TEXT,
                size,
                false);
        if (!small) center(Lang.t("recipe_board.operations"), midX - 38, midY + 40, 76, DIM);
        if (hot && worldX(mx) > x + RAIL && worldX(mx) < x + WIDTH - RAIL && worldY(my) > y + TOP)
            tip =
                    (machine.stack == null ? title : Plan.label(machine.stack))
                            + ("  " + Lang.t("recipe_board.total_operations") + " ")
                            + n.recipe.runs;
        for (int i = 0; i < n.inputs.size(); i++) drawPort(n, n.inputs.get(i), i, false);
        for (int i = 0; i < n.outputs.size(); i++) drawPort(n, n.outputs.get(i), i, true);
        long total = n.recipe.runs;
        boolean now = current() == n, ready = n.ready();
        String status =
                ready
                        ? Lang.t("recipe_board.done")
                        : n.remaining() == 0
                                ? (Lang.t("recipe_board.take") + "  ") + n.live.pickup
                                : now
                                        ? Lang.t("recipe_board.current_step")
                                        : n.target
                                                ? Lang.t("recipe_board.plan_goal")
                                                : Lang.t("recipe_board.remaining");
        if (n.live != null && n.live.waitingForOutput()) status = n.live.loadStatus();
        int fill =
                (int)
                        ((WIDTH - 10)
                                * Math.min(
                                        1.0,
                                        Math.max(0, total - n.remaining())
                                                / (double) Math.max(1, total)));
        box(x + 4, b, WIDTH - 8, 16, now ? 0xff21423f : 0xff181b1e, 0xff0d1013);
        rect(x + 5, b + 1, fill, 14, 0xff2c584f);
        scaled(status, x + 10, b + 3, 204, ready || now ? GOOD : n.target ? OUT : IN, 1.23, false);
        if (!ready && n.remaining() > 0)
            scaled(
                    number(n.remaining()) + " / " + number(total),
                    x + WIDTH - 10,
                    b + 3,
                    100,
                    TEXT,
                    1.25,
                    true);
        if (hot && worldY(my) > b)
            tip =
                    (Lang.t("recipe_board.operations_left") + " ")
                            + n.remaining()
                            + (" " + Lang.t("recipe_board.of") + " ")
                            + total
                            + (" " + Lang.t("recipe_board.including_stock"));
    }

    private void drawPort(Node n, Port p, int i, boolean output) {
        int x = n.x + (output ? WIDTH - RAIL : 4), y = n.y + TOP + i * ROW, w = RAIL - 4;
        boolean hot = hover == n && port(n, mx, my) == p,
                wired = !p.links.isEmpty(),
                lit = hot || traced.contains(p);
        int ink = output ? OUT : IN;
        int edge = lit ? AMBER : wired ? 0xff41444b : output ? 0xff8a6048 : 0xff4b6884;
        box(
                x,
                y,
                w,
                ROW - 2,
                lit ? 0xff493d2d : wired ? 0xff22292e : output ? 0xff342d2a : 0xff282f38,
                edge);
        if (!wired && !lit && zoom >= .45)
            ArrowFlow.hatch(x + 1, y + 1, w - 2, ROW - 4, output ? 0x42362e : 0x313d4a);
        rect(x + 2, y + ROW - 4, w - 4, 1, 0x77000000);
        int slot = output ? x + w - 35 : x + 3;
        icon(p.stack, slot, y + 5, 32);
        int anchor = output ? x + w - 38 : x + 38;
        String qty = "×" + number(p.amount);
        double scale = Math.min(zoom < .53 ? 2.38 : 1.75, 72.0 / Math.max(1, Draw.width(qty)));
        scaled(qty, anchor, y + 4, 72, lit ? AMBER : ink, scale, output);
        if (zoom < .53) {
            scaled(p.name, anchor, y + 25, 72, TEXT, 1.58, output);
        } else if (Draw.width(p.name) <= 72) {
            scaled(
                    p.name,
                    anchor,
                    y + 24,
                    72,
                    TEXT,
                    Math.min(1.25, 72.0 / Math.max(1, Draw.width(p.name))),
                    output);
        } else {
            String first = Surface.trim(p.name, 72, 10.5f, false).replace("…", "");
            int cut = first.lastIndexOf(' ');
            if (cut > 2) first = first.substring(0, cut);
            scaled(first, anchor, y + 20, 72, TEXT, 1, output);
            scaled(p.name.substring(first.length()).trim(), anchor, y + 30, 72, TEXT, 1, output);
        }
        if (wired) {
            int socket = output ? n.x + WIDTH : n.x, cy = n.portY(i);
            int tint = 0xff000000 | p.tint;
            box(socket - 4, cy - 9, 8, 18, tint, lit ? TEXT : 0xff101419);
            rect(socket - 2, cy - 7, 4, 3, lit ? TEXT : 0x75ffffff);
        }
        if (hot) {
            String action =
                    output ? Lang.t("recipe_board.used_in") : Lang.t("recipe_board.how_to_craft");
            if (wired) {
                int j = branches.getOrDefault(p, 0);
                Node next = p.links.get(j);
                action += " · " + Plan.label(next.recipe.output.itemStack);
                if (p.links.size() > 1) action += "  " + (j + 1) + "/" + p.links.size();
            } else
                action =
                        output
                                ? Lang.t("recipe_board.output_label")
                                : p.reusable
                                        ? Lang.t("recipe_board.tool_or_catalyst")
                                        : Lang.t("recipe_board.raw_material");
            tip = p.name + " ×" + p.amount + "   /   " + action;
        }
    }

    private boolean hit(int x, int y, int w, int h, Runnable fn) {
        View.Rect region = new View.Rect(x, y, w, h);
        buttons.add(new Panel.Hit(region, fn));
        return region.has(mx, my);
    }

    private void key(int x, int y, int w, String s, boolean active, Runnable onClick) {
        boolean over = hit(x, y, w, 20, onClick);
        box(
                x,
                y,
                w,
                20,
                over ? 0xff444952 : active ? 0xff20363f : 0xff26282d,
                over ? LINE : 0xff101114);
        if (active) Surface.round(x + 5, y + 18, w - 10, 1.5f, .7f, GOOD);
        center(s, x, y + 6, w, active ? CYAN : TEXT);
    }

    private void chooseStep(int direction) {
        if (Client.plan == graph.plan && Client.moveStep(direction)) {
            graph.refresh();
            focus(current(), true);
        }
    }

    private void toolbar() {
        rect(0, 0, width, BAR, 0xff101114);
        rect(0, BAR - 1, width, 1, EDGE);
        int end = width - 5;
        key(end - 23, 5, 23, "X", false, this::closeBoard);
        end -= 28;
        key(end - 23, 5, 23, "+", false, () -> zoomStep(cx(), cy(), 1));
        key(
                end - 71,
                5,
                46,
                (zoom < .01 ? "<1" : Long.toString(Math.round(100 * zoom))) + "%",
                false,
                () -> zoomStep(cx(), cy(), 0));
        key(end - 96, 5, 23, "-", false, () -> zoomStep(cx(), cy(), -1));
        end -= 101;
        key(end - 56, 5, 56, Lang.t("recipe_board.fit"), false, this::fitAll);
        end -= 59;
        int auto = width < 530 ? 38 : 89;
        key(
                end - auto,
                5,
                auto,
                width < 530 ? Lang.t("recipe_board.auto") : Lang.t("recipe_board.arrange"),
                false,
                () -> {
                    foldedStages.clear();
                    graph.arrange();
                    fitAll();
                    readableStart();
                });
        end -= auto + 5;
        if (width >= 610) {
            key(
                    end - 57,
                    5,
                    57,
                    Lang.t("recipe_board.go_to_goal"),
                    false,
                    () -> focus(graph.goal, true));
            end -= 60;
        }
        if (width >= 665) {
            Node next = current();
            key(
                    end - 89,
                    5,
                    89,
                    Lang.t("recipe_board.current_step_label"),
                    next != null && selected == next,
                    () -> focus(next == null ? graph.goal : next, true));
            end -= 93;
        }
        if (width >= 800) {
            int pos = end - 114;
            key(pos, 5, 21, "<", false, () -> chooseStep(-1));
            String stage =
                    graph.plan.current() == null
                            ? "—"
                            : (graph.plan.currentIndex + 1) + " / " + graph.plan.tasks.size();
            center(stage, pos + 21, 11, 67, GOOD);
            key(pos + 88, 5, 21, ">", false, () -> chooseStep(1));
            if (mx >= pos && mx < end && my >= 5 && my < 25)
                tip = Lang.t("recipe_board.switch_steps_without_marking_one_complete");
            end -= 116;
        }
        if (end >= 128) {
            key(
                    end - 83,
                    5,
                    83,
                    Lang.t("favorite_panel.categories"),
                    graph.grouped,
                    this::toggleGrouping);
            end -= 86;
        }
        int start = 5;
        if (width >= 520) {
            key(
                    5,
                    5,
                    23,
                    rail ? "<" : ">",
                    rail,
                    () -> {
                        rail = !rail;
                        resize(width, height);
                    });
            start = 32;
        }
        if (end - start > 48) {
            int size = Math.min(end - start, 304);
            rect(start, 4, size, 23, TILE);
            rect(start, 26, size, 2, CYAN);
            item(graph.goal.recipe.output.itemStack, start + 5, 7);
            String qty = "×" + number(graph.goal.recipe.want);
            right(qty, start + size - 7, 12, AMBER);
            fit(
                    Plan.label(graph.goal.recipe.output.itemStack),
                    start + 26,
                    12,
                    size - 39 - Draw.width(qty),
                    TEXT);
        }
        rect(0, height - FOOT, width, FOOT, 0xff101114);
        rect(0, height - FOOT, width, 1, EDGE);
        String help =
                Keys.display(Client.Action.NEXT.key)
                        + " / "
                        + Keys.display(Client.Action.PREVIOUS.key)
                        + (" " + Lang.t("recipe_board.step_wheel_zoom_lmb_jump_or"))
                        + (" " + Lang.t("recipe_board.back_0_fit"));
        String count =
                graph.nodes.size()
                        + (" " + Lang.t("recipe_board.ops") + "   ")
                        + graph.wires.size()
                        + (" " + Lang.t("recipe_board.links"));
        right(count, width - 9, height - 13, DIM);
        fit(help, 8, height - 13, width - 25 - Draw.width(count), DIM);
    }

    private static final class Entry {
        final String label, amount, detail;
        final ItemStack stack;
        final Node node;

        Entry(Node node, ItemStack stack, String label, String amount, String detail) {
            this.node = node;
            this.stack = stack;
            this.label = label;
            this.amount = amount;
            this.detail = detail;
        }
    }

    private void railTab(int x, String name, boolean choice) {
        boolean over =
                hit(
                        x,
                        BAR,
                        55,
                        17,
                        () -> {
                            stages = choice;
                            scroll = 0;
                        });
        if (over || choice == stages) rect(x, BAR, 55, 17, over ? 0xff34424b : 0xff20363f);
        if (choice == stages) rect(x + 3, BAR + 16, 49, 1, GOOD);
        center(name, x, BAR + 5, 55, choice == stages ? GOOD : TEXT);
    }

    private void jump(Node n) {
        int previous = scroll;
        focus(n, true);
        scroll = previous;
    }

    private boolean matches(StageSummary.Component item, String q) {
        if (q.isEmpty() || FavoriteLibrary.normalize(item.name).contains(q)) return true;
        for (String machine : item.uses.keySet())
            if (FavoriteLibrary.normalize(machine).contains(q)) return true;
        return false;
    }

    private void stages(String q) {
        int top = BAR + 40, rows = visibleRows();
        lines = 0;
        for (StageSummary.Group group : graph.sections) {
            boolean all = q.isEmpty() || FavoriteLibrary.normalize(group.title).contains(q);
            int visible = 0;
            boolean fold = q.isEmpty() && foldedStages.contains(group);
            for (StageSummary.Component item : group.items)
                if (all || matches(item, q)) visible += 1 + item.uses.size();
            if (visible > 0) lines += 1 + (fold ? 0 : visible);
        }
        scroll = View.clamp(scroll, 0, maxScroll());
        int index = -scroll;
        for (StageSummary.Group group : graph.sections) {
            boolean all = q.isEmpty() || FavoriteLibrary.normalize(group.title).contains(q);
            boolean fold = q.isEmpty() && foldedStages.contains(group);
            int count = 0;
            for (StageSummary.Component item : group.items) if (all || matches(item, q)) count++;
            if (count == 0) continue;
            int y = top + index * 16;
            if (index >= 0 && index < rows) {
                boolean over =
                        hit(
                                2,
                                y,
                                left - 7,
                                15,
                                () -> {
                                    if (!foldedStages.remove(group)) foldedStages.add(group);
                                });
                int ink =
                        group.note != null
                                ? group.note.ink
                                : group.stage < 0 ? AMBER : group.stage == 0 ? IN : GOOD;
                rect(2, y, left - 7, 15, over ? 0xff34444b : 0xff282f37);
                rect(2, y, 2, 15, ink);
                String rank =
                        group.stage < 0
                                ? "="
                                : graph.grouped && group.note == null
                                        ? "·"
                                        : String.format(
                                                Locale.ROOT,
                                                "%02d",
                                                group.stage + (graph.grouped ? 0 : 1));
                text(rank, 8, y + 4, ink);
                fit(group.title, 27, y + 4, left - 73, TEXT);
                right(count + "  " + (fold ? "+" : "-"), left - 10, y + 4, DIM);
                if (over) tip = group.title + "  ·  " + count + (" " + Lang.t("client.items"));
            }
            index++;
            if (fold) continue;
            for (StageSummary.Component item : group.items) {
                if (!all && !matches(item, q)) continue;
                Node origin = item.focus();
                y = top + index * 16;
                if (index >= 0 && index < rows) {
                    boolean over = hit(3, y, left - 8, 16, () -> jump(origin));
                    if (over || selected == origin)
                        rect(3, y, left - 8, 16, over ? 0xff34454b : 0xff203a40);
                    icon(item.stack, 8, y + 1, 14);
                    String total = "×" + number(item.amount);
                    fit(item.name, 26, y + 4, left - 42 - Draw.width(total), TEXT);
                    right(total, left - 10, y + 4, group.stage < 0 ? AMBER : IN);
                    if (over)
                        tip =
                                item.name
                                        + " ×"
                                        + item.amount
                                        + (item.reusable
                                                ? (" " + Lang.t("recipe_board.reusable"))
                                                : (" " + Lang.t("recipe_board.whole_plan")))
                                        + (item.producer == null
                                                ? ""
                                                : "   ·   " + item.producer.recipe.stationName());
                }
                index++;
                int i = 0;
                for (Map.Entry<String, StageSummary.Destination> target : item.uses.entrySet()) {
                    StageSummary.Destination use = target.getValue();
                    Node n = use.node;
                    y = top + index * 16;
                    if (index >= 0 && index < rows) {
                        boolean over = hit(3, y, left - 8, 16, () -> jump(n));
                        if (over || selected == n)
                            rect(3, y, left - 8, 16, over ? 0xff34454b : 0xff203a40);
                        rect(14, y, 1, ++i == item.uses.size() ? 8 : 16, LINE);
                        rect(14, y + 7, 7, 1, LINE);
                        MachineIcon icon =
                                graph.plan.icons.getOrDefault(n.recipe.id, MachineIcon.NONE);
                        icon(icon.stack, 23, y + 1, 13);
                        String name = icon.prefix() + target.getKey();
                        String qty = "×" + number(use.amount);
                        fit(name, 40, y + 4, left - 56 - Draw.width(qty), over ? TEXT : DIM);
                        right(qty, left - 10, y + 4, GOOD);
                        if (over)
                            tip =
                                    item.name
                                            + " ×"
                                            + use.amount
                                            + " → "
                                            + name
                                            + " · "
                                            + String.join(", ", use.products);
                    } else i++;
                    index++;
                }
            }
        }
        if (lines == 0) fit(Lang.t("recipe_board.nothing_found"), 8, top + 6, left - 16, DIM);
    }

    private void rail() {
        int y = BAR;
        rect(0, y, left, height - y - FOOT, 0xff171b1f);
        rect(left - 1, y, 1, height - y - FOOT, EDGE);
        rect(0, y, left - 1, 17, 0xff282b31);
        railTab(2, Lang.t("recipe_board.stages"), true);
        railTab(59, Lang.t("recipe_board.summary"), false);
        long done = graph.nodes.stream().filter(Node::ready).count();
        right(done + " / " + graph.nodes.size(), left - 8, y + 5, GOOD);
        box(4, y + 19, left - 9, 16, 0xff0d0e11, filter.isFocused() ? CYAN : LINE);
        filter.drawTextBox();
        String q = filter.getText().trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty() && !filter.isFocused())
            fit(Lang.t("recipe_board.filter_resources"), 9, y + 24, left - 20, 0xff909299);
        if (stages) {
            stages(FavoriteLibrary.normalize(q));
            railFooter(y + 40);
            return;
        }
        List<Entry> inputs = new ArrayList<>(),
                outputs = new ArrayList<>(),
                internal = new ArrayList<>(),
                machines = new ArrayList<>();
        for (Plan.Need need : graph.materials) {
            String name = Plan.label(need.item.itemStack);
            if (name.toLowerCase(Locale.ROOT).contains(q))
                inputs.add(
                        new Entry(
                                graph.uses.get(need),
                                need.item.itemStack,
                                name,
                                "×" + number(need.total()),
                                (Lang.t("recipe_board.have") + " ")
                                        + need.have
                                        + " / "
                                        + need.total()
                                        + ("   " + Lang.t("base_screen.in_stock_hint") + " ")
                                        + need.located
                                        + ("   " + Lang.t("recipe_board.missing") + " ")
                                        + need.free()));
        }
        for (Node n : graph.nodes) {
            for (Port port : n.outputs)
                if (port.name.toLowerCase(Locale.ROOT).contains(q))
                    (port.links.isEmpty() || n.target ? outputs : internal)
                            .add(
                                    new Entry(
                                            n,
                                            port.stack,
                                            port.name,
                                            "×" + number(port.amount),
                                            (Lang.t("recipe_board.step") + " ")
                                                    + n.number
                                                    + "  ·  "
                                                    + n.recipe.machine()));
            MachineIcon icon = graph.plan.icons.getOrDefault(n.recipe.id, MachineIcon.NONE);
            String name = icon.prefix() + n.recipe.machine();
            if (name.toLowerCase(Locale.ROOT).contains(q)
                    || n.outputs.get(0).name.toLowerCase(Locale.ROOT).contains(q))
                machines.add(
                        new Entry(
                                n,
                                icon.stack,
                                name,
                                "×" + number(n.recipe.runs),
                                n.outputs.get(0).name
                                        + ("   "
                                                + Lang.t("recipe_board.operations_left_label")
                                                + " ")
                                        + n.remaining()));
        }
        List<List<Entry>> groups = Arrays.asList(inputs, outputs, internal, machines);
        String[] titles = {
            Lang.t("recipe_board.inputs"),
            Lang.t("recipe_board.outputs"),
            Lang.t("recipe_board.components"),
            Lang.t("recipe_board.machines")
        };
        int[] inks = {IN, OUT, 0xffb7b9cc, GOOD};
        lines = 0;
        for (int i = 0; i < groups.size(); i++)
            lines += 1 + (folded.contains(i) && q.isEmpty() ? 0 : groups.get(i).size());
        scroll = View.clamp(scroll, 0, maxScroll());
        int index = 0, top = y + 40;
        for (int g = 0; g < groups.size(); g++) {
            final int group = g;
            boolean fold = folded.contains(g) && q.isEmpty();
            int row = top + (index++ - scroll) * 16;
            if (row >= top && row < top + visibleRows() * 16) {
                boolean over =
                        hit(
                                2,
                                row,
                                left - 6,
                                15,
                                () -> {
                                    if (!folded.remove(group)) folded.add(group);
                                });
                rect(1, row, left - 4, 14, over ? 0xff3d434c : 0xff2b2e34);
                text((fold ? "+  " : "-  ") + titles[g], 5, row + 3, inks[g]);
                right("" + groups.get(g).size(), left - 9, row + 3, DIM);
            }
            if (fold) continue;
            for (Entry entry : groups.get(g)) {
                row = top + (index++ - scroll) * 16;
                if (row < top || row >= top + visibleRows() * 16) continue;
                boolean over = hit(3, row, left - 8, 16, () -> focus(entry.node, true));
                if (over || entry.node != null && selected == entry.node)
                    rect(3, row, left - 8, 16, over ? 0xff393f49 : 0xff233f4d);
                icon(entry.stack, 7, row + 1, 14);
                fit(entry.label, 25, row + 4, left - 38 - Draw.width(entry.amount), TEXT);
                right(entry.amount, left - 9, row + 4, inks[g]);
                if (over) tip = entry.label + " " + entry.amount + "  ·  " + entry.detail;
            }
        }
        railFooter(top);
    }

    private void railFooter(int top) {
        railBar.layout(left - 3, top, visibleRows() * 16, scroll, visibleRows(), lines);
        railBar.draw(mx, my);
        if (railBar.active() || railBar.over(mx, my)) tip = null;
        int base = height - FOOT - 23;
        String status = graph.plan.complete ? Lang.t("options.done") : graph.plan.currentHint();
        boolean hot = hit(3, base, left - 7, 20, () -> focus(current(), true));
        rect(3, base, left - 7, 20, hot ? 0xff405551 : 0xff213834);
        fit(status, 8, base + 6, left - 16, GOOD);
        if (hot) tip = status;
    }

    private void tooltip() {
        if (tip == null) return;
        String label = clip(tip, width - 24);
        int w = Draw.width(label) + 12;
        int x = View.clamp(mx + 10, 3, width - w - 4), y = my < 51 ? my + 16 : my - 23;
        box(x, y, w, 18, 0xff101317, LINE);
        text(label, x + 6, y + 5, TEXT);
    }
}
