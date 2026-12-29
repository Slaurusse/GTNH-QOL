package io.github.gtnhqol.editor.client.ui;

import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.widgets.ListWidget;

import java.util.function.BooleanSupplier;

/** Restores after layout, when ModularUI knows the actual scroll range. */
public final class RememberedList extends ListWidget<IWidget, RememberedList> {

    private String key;
    private int restore;
    private BooleanSupplier ready = () -> true;
    private boolean laidOut;

    public RememberedList(String key) {
        this.key = key;
        restore = UiMemory.number(key, 0);
    }

    public void remember() {
        if (getScrollData() != null && restore < 0) UiMemory.put(key, getScrollData().getScroll());
    }

    public void rememberAs(String key) {
        remember();
        this.key = key;
        restore = UiMemory.number(key, 0);
    }

    public RememberedList restoreWhen(BooleanSupplier ready) {
        this.ready = ready;
        return this;
    }

    private void restorePosition() {
        if (laidOut && restore >= 0 && ready.getAsBoolean() && getScrollData() != null) {
            getScrollData().scrollTo(getScrollArea(), restore);
            restore = -1;
        }
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        restorePosition();
    }

    @Override
    public void beforeResize(boolean onOpen) {
        laidOut = false;
        super.beforeResize(onOpen);
    }

    @Override
    public boolean layoutWidgets() {
        boolean ready = super.layoutWidgets();
        laidOut = ready;
        if (ready) restorePosition();
        return ready;
    }
}
