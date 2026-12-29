package io.github.gtnhqol.editor.client.ui;

import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;

public class CardPanel extends ModularPanel {

    public CardPanel(String name) {
        super(name);
    }

    @Override
    public boolean isDraggable() {
        return false;
    }

    @Override
    public boolean shouldAnimate() {
        return false;
    }

    @Override
    public void drawBackground(ModularGuiContext context, WidgetThemeEntry<?> theme) {
        UiTheme.card(getArea().width, getArea().height, false);
        UiTheme.rect(1, 1, getArea().width - 2, 43, UiTheme.RAISED);
        UiTheme.rect(1, 44, getArea().width - 2, getArea().height - 45, UiTheme.CANVAS);
    }
}
