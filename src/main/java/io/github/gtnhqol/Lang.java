package io.github.gtnhqol;

import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** QOL has its own language. Never change Minecraft's locale or rewrite user-supplied names. */
public final class Lang {
    private static final String PREFIX = "ui.gtnhqol.";
    private static final Map<String, String> EN = load("en_US"), RU = load("ru_RU");
    private static final Map<String, String> LEGACY = new HashMap<>();
    private static Map<String, String> active = EN;
    private static final String CHAT = "§b[QOL] §r";

    static {
        // Bridge 0.3.5 sends these six status messages as plain text.
        RU.forEach(
                (key, text) -> {
                    if (key.startsWith("server_bridge.")) LEGACY.put(CHAT + text, key);
                });
    }

    private static Map<String, String> load(String locale) {
        Map<String, String> labels = new HashMap<>();
        String path = "/assets/gtnhqol/lang/" + locale + ".lang";
        InputStream resource = Lang.class.getResourceAsStream(path);
        if (resource == null) return labels;
        try (BufferedReader reader =
                new BufferedReader(new InputStreamReader(resource, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                int split = line.indexOf('=');
                if (split > 0 && line.startsWith(PREFIX))
                    labels.put(line.substring(PREFIX.length(), split), line.substring(split + 1));
            }
        } catch (IOException error) {
            java.util.logging.Logger.getLogger("GTNH QOL")
                    .warning("Cannot read " + path + ": " + error);
        }
        return labels;
    }

    static void select(String locale) {
        active = "ru_RU".equals(locale) ? RU : EN;
    }

    static boolean russian() {
        return active == RU;
    }

    public static String t(String key) {
        String value = active.get(key);
        return value != null ? value : EN.getOrDefault(key, key);
    }

    public static String format(String key, Object... args) {
        String text = t(key);
        return args.length == 0 ? text : String.format(Locale.ROOT, text, args);
    }

    private static IChatComponent editor(IChatComponent component) {
        if (!(component instanceof ChatComponentTranslation)) return component;
        ChatComponentTranslation translation = (ChatComponentTranslation) component;
        String key = translation.getKey();
        if (!key.startsWith(PREFIX + "editor.") || !EN.containsKey(key.substring(PREFIX.length())))
            return component;
        Object[] args = translation.getFormatArgs().clone();
        for (int i = 0; i < args.length; i++)
            if (args[i] instanceof IChatComponent)
                args[i] = ((IChatComponent) args[i]).getFormattedText();
        IChatComponent copy =
                new ChatComponentText(format(key.substring(PREFIX.length()), args))
                        .setChatStyle(component.getChatStyle().createShallowCopy());
        for (IChatComponent sibling : component.getSiblings())
            copy.appendSibling(sibling.createCopy());
        return copy;
    }

    static IChatComponent chat(IChatComponent message) {
        if (message instanceof ChatComponentTranslation) return editor(message);
        if (!(message instanceof ChatComponentText)) return message;
        String text = message.getUnformattedTextForChat();
        if (message.getSiblings().isEmpty()) {
            String key = LEGACY.get(text);
            if (key != null)
                return new ChatComponentText(CHAT + t(key))
                        .setChatStyle(message.getChatStyle().createShallowCopy());
        } else if ("[QOL] ".equals(text)) {
            IChatComponent copy = message.createCopy();
            List<IChatComponent> parts = copy.getSiblings();
            for (int i = 0; i < parts.size(); i++) parts.set(i, editor(parts.get(i)));
            return copy;
        }
        return message;
    }

    private Lang() {}
}
