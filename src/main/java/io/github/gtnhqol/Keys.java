package io.github.gtnhqol;

import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/** Container input events carry only the base key. Controlling keeps the modifier separately. */
final class Keys {
    private Keys() {}

    static String modifier(KeyBinding key) {
        String actual = configured(key);
        if ("NONE".equals(actual)
                && (key.getKeyCode() == Keyboard.KEY_UP
                                && "gtnhqol.next".equals(key.getKeyDescription())
                        || key.getKeyCode() == Keyboard.KEY_DOWN
                                && "gtnhqol.previous".equals(key.getKeyDescription())))
            return "CONTROL";
        return actual;
    }

    private static String configured(KeyBinding key) {
        try {
            Object value = key.getClass().getMethod("controlling$getKeyModifier").invoke(key);
            return value instanceof Enum<?> ? ((Enum<?>) value).name() : String.valueOf(value);
        } catch (NoSuchMethodException absent) {
            return "NONE";
        } catch (ReflectiveOperationException | LinkageError failure) {
            return "UNKNOWN";
        }
    }

    static boolean matches(KeyBinding key, int code) {
        if (code == 0 || key.getKeyCode() != code) return false;
        return accepts(
                modifier(key),
                code,
                Keyboard.isKeyDown(Keyboard.KEY_LCONTROL)
                        || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL),
                Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT),
                Keyboard.isKeyDown(Keyboard.KEY_LMENU) || Keyboard.isKeyDown(Keyboard.KEY_RMENU));
    }

    static boolean down(KeyBinding key, int code) {
        return matches(key, code)
                && (code > 0
                        ? code < Keyboard.KEYBOARD_SIZE && Keyboard.isKeyDown(code)
                        : code >= -100
                                && code + 100 < Mouse.getButtonCount()
                                && Mouse.isButtonDown(code + 100));
    }

    static boolean accepts(String mod, int code, boolean ctrl, boolean shift, boolean alt) {
        if (code == Keyboard.KEY_LCONTROL || code == Keyboard.KEY_RCONTROL) ctrl = false;
        if (code == Keyboard.KEY_LSHIFT || code == Keyboard.KEY_RSHIFT) shift = false;
        if (code == Keyboard.KEY_LMENU || code == Keyboard.KEY_RMENU) alt = false;
        if ("NONE".equals(mod)) return !ctrl && !shift && !alt;
        if ("CONTROL".equals(mod)) return ctrl && !shift && !alt;
        if ("SHIFT".equals(mod)) return shift && !ctrl && !alt;
        return "ALT".equals(mod) && alt && !ctrl && !shift;
    }

    static String display(KeyBinding key) {
        if (key.getKeyCode() == 0) return "—";
        String mod = modifier(key);
        String prefix =
                "CONTROL".equals(mod)
                        ? "Ctrl + "
                        : "SHIFT".equals(mod) ? "Shift + " : "ALT".equals(mod) ? "Alt + " : "";
        return prefix + GameSettings.getKeyDisplayString(key.getKeyCode());
    }
}
