package io.github.gtnhqol.editor.client.ui;

import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.widget.Widget;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;

import org.lwjgl.input.Keyboard;

import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** Small independent controls. Their input, focus, bounds and clipping are owned by ModularUI. */
public final class UiWidgets {

    private UiWidgets() {}

    public static class Label extends Widget<Label> {

        private final Supplier<String> text;
        private final int color;

        public Label(Supplier<String> text, int color) {
            this.text = text;
            this.color = color;
            height(20);
        }

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> theme) {
            UiTheme.fit(text.get(), 2, 5, getArea().width - 4, color);
        }
    }

    public static class Action extends Widget<Action> implements Interactable {

        protected final Supplier<String> title, description;
        private final Runnable action;
        protected BooleanSupplier available = () -> true;
        protected BooleanSupplier selected = () -> false;

        public Action(Supplier<String> title, Supplier<String> description, Runnable action) {
            this.title = title;
            this.description = description;
            this.action = action;
            height(46);
            tooltip()
                    .tooltipBuilder(
                            t -> {
                                t.addLine(
                                        com.cleanroommc.modularui.api.drawable.IKey.str(
                                                title.get()));
                                if (!description.get().isEmpty())
                                    t.addLine(
                                            com.cleanroommc.modularui.api.drawable.IKey.str(
                                                    description.get()));
                            })
                    .showUpTimer(12);
        }

        public Action available(BooleanSupplier available) {
            this.available = available;
            return this;
        }

        public Action selected(BooleanSupplier selected) {
            this.selected = selected;
            return this;
        }

        @Override
        public boolean canHover() {
            return true;
        }

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> theme) {
            int w = getArea().width, h = getArea().height;
            boolean active = available.getAsBoolean();
            UiTheme.card(w, h, active && isHovering());
            if (selected.getAsBoolean()) UiTheme.rect(1, 1, 2, h - 2, UiTheme.ACCENT);
            boolean compact = h < 32;
            int inset =
                    compact && w < 65 ? Math.max(3, (w - UiTheme.FONT.width(title.get())) / 2) : 10;
            UiTheme.fit(
                    title.get(),
                    inset,
                    compact ? (h - 9) / 2F : 8,
                    w - inset - (compact ? 3 : 10),
                    active ? UiTheme.TEXT : UiTheme.MUTED);
            if (!compact) UiTheme.rect(1, 22, w - 2, 1, UiTheme.HAIR);
            if (!compact) UiTheme.fit(description.get(), 10, 26, w - 20, UiTheme.MUTED);
        }

        @Override
        public Result onMousePressed(int button) {
            if (button != 0) return Result.IGNORE;
            if (available.getAsBoolean()) {
                Interactable.playButtonClickSound();
                action.run();
            }
            return Result.SUCCESS;
        }
    }

    public static final class Toggle extends Action {

        private final BooleanSupplier value;

        public Toggle(
                Supplier<String> title,
                Supplier<String> description,
                BooleanSupplier value,
                Runnable action) {
            super(title, description, action);
            this.value = value;
        }

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> theme) {
            int w = getArea().width, h = getArea().height;
            UiTheme.card(w, h, available.getAsBoolean() && isHovering());
            UiTheme.fit(title.get(), 10, 9, w - 56, UiTheme.TEXT);
            UiTheme.rect(1, 22, w - 2, 1, UiTheme.HAIR);
            UiTheme.fit(description.get(), 10, 26, w - 20, UiTheme.MUTED);
            UiTheme.toggle(w - 36, 9, value.getAsBoolean());
        }
    }

    public static final class Slider extends Widget<Slider> implements Interactable {

        private final Supplier<String> title, formatted;
        private final IntSupplier value;
        private final IntConsumer update;
        private final Runnable commit;
        private final int min, max, step;
        private boolean dragging;

        public Slider(
                Supplier<String> title,
                Supplier<String> formatted,
                int min,
                int max,
                int step,
                IntSupplier value,
                IntConsumer update,
                Runnable commit) {
            this.title = title;
            this.formatted = formatted;
            this.min = min;
            this.max = max;
            this.step = step;
            this.value = value;
            this.update = update;
            this.commit = commit;
            height(46);
        }

        @Override
        public boolean canHover() {
            return true;
        }

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> theme) {
            int w = getArea().width;
            UiTheme.card(w, getArea().height, isHovering() || dragging);
            UiTheme.fit(
                    title.get(),
                    10,
                    8,
                    w - 20 - UiTheme.FONT.width(formatted.get()) - 8,
                    UiTheme.TEXT);
            UiTheme.right(formatted.get(), w - 10, 8, UiTheme.ACCENT);
            UiTheme.rect(12, 32, w - 24, 3, UiTheme.EDGE);
            float fill = (w - 24) * (value.getAsInt() - min) / (float) Math.max(1, max - min);
            UiTheme.rect(12, 32, fill, 3, UiTheme.ACCENT);
            UiTheme.rect(9 + fill, 29, 6, 9, UiTheme.TEXT);
        }

        private void update() {
            float fraction =
                    Math.max(
                            0,
                            Math.min(
                                    1, (getContext().getMouseX() - 12F) / (getArea().width - 24F)));
            update.accept(
                    Math.max(
                            min,
                            Math.min(max, min + Math.round(fraction * (max - min) / step) * step)));
        }

        @Override
        public Result onMousePressed(int button) {
            if (button != 0) return Result.IGNORE;
            dragging = true;
            update();
            return Result.SUCCESS;
        }

        @Override
        public void onMouseDrag(int button, long time) {
            if (dragging) update();
        }

        @Override
        public boolean onMouseRelease(int button) {
            if (dragging) {
                dragging = false;
                commit.run();
            }
            return true;
        }
    }

    public static final class Binding extends Action {

        private final KeyBinding binding;
        private final BooleanSupplier listening;

        public Binding(
                Supplier<String> title,
                KeyBinding binding,
                BooleanSupplier listening,
                Runnable listen) {
            super(title, () -> "", listen);
            this.binding = binding;
            this.listening = listening;
        }

        @Override
        public void draw(ModularGuiContext context, WidgetThemeEntry<?> theme) {
            int w = getArea().width;
            UiTheme.card(w, getArea().height, listening.getAsBoolean() || isHovering());
            UiTheme.fit(title.get(), 10, 8, w - 20, UiTheme.TEXT);
            String key =
                    listening.getAsBoolean()
                            ? UiTheme.tr("bind.listening")
                            : Minecraft.getMinecraft()
                                    .gameSettings
                                    .getKeyDisplayString(binding.getKeyCode());
            UiTheme.fit(key, 10, 26, w - 20, UiTheme.ACCENT);
        }
    }

    public static void assign(KeyBinding binding, int code) {
        binding.setKeyCode(code == Keyboard.KEY_DELETE ? Keyboard.KEY_NONE : code);
        KeyBinding.resetKeyBindingArrayAndHash();
        Minecraft.getMinecraft().gameSettings.saveOptions();
    }
}
