package io.github.gtnhqol;

import io.github.gtnhqol.bridge.TeamQuery;

import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Match only the bridge's item replies to the exact stacks in the last team search. */
final class TeamChat {
    private static final Pattern OWNER = Pattern.compile("§b\\[QOL] §a[^\\r\\n]+ §7· §f");
    private static final Pattern COUNT = Pattern.compile(" §6×[0-9]+");
    private final Map<String, List<ItemStack>> byKey = new HashMap<>();
    private final long sent = System.nanoTime();

    TeamChat(List<ItemStack> wanted) {
        // GregTech can compose the display name from the material and prefix.
        // The bare .name translation sent by the bridge need not exist.
        for (int i = 0; i < Math.min(wanted.size(), TeamQuery.LIMIT); i++) {
            ItemStack stack = wanted.get(i);
            try {
                if (stack.hasDisplayName()) continue; // Already sent as literal text.
                String key = stack.getUnlocalizedName() + ".name";
                byKey.computeIfAbsent(key, k -> new ArrayList<>()).add(stack.copy());
            } catch (RuntimeException | LinkageError ignored) {
                // A broken mod label must not prevent the inventory query.
            }
        }
    }

    // Resolve the actual item at reply time using Minecraft's current language and resource
    // packs. The independent QOL language controls only our UI and the source annotation.
    private String itemName(String key) {
        List<ItemStack> candidates = byKey.get(key);
        if (candidates == null) return null;
        String title = null;
        try {
            for (ItemStack stack : candidates) {
                String name = Plan.label(stack);
                // Multiple NBT variants may share a key. Never guess which one was found.
                if (title != null && !title.equals(name)) return null;
                title = name;
            }
        } catch (RuntimeException | LinkageError unsupported) {
            return null;
        }
        return title;
    }

    IChatComponent localize(IChatComponent message) {
        if (!(message instanceof ChatComponentText)
                || System.nanoTime() - sent > TimeUnit.SECONDS.toNanos(30)) return message;
        List<IChatComponent> parts = message.getSiblings();
        if (parts.size() != 2
                || !(parts.get(1) instanceof ChatComponentText)
                || !OWNER.matcher(message.getUnformattedTextForChat()).matches()
                || !COUNT.matcher(parts.get(1).getUnformattedTextForChat()).matches())
            return message;
        String prefix = message.getUnformattedTextForChat();
        if (prefix.contains(" §7[Backpack ×")) {
            IChatComponent translated =
                    new ChatComponentText(
                                    prefix.replace(
                                            " §7[Backpack ×",
                                            " §7[" + Lang.t("team.packed") + " ×"))
                            .setChatStyle(message.getChatStyle().createShallowCopy());
            for (IChatComponent part : parts) translated.appendSibling(part.createCopy());
            message = translated;
        }
        if (!(parts.get(0) instanceof ChatComponentTranslation)) return message;
        ChatComponentTranslation item = (ChatComponentTranslation) parts.get(0);
        if (item.getFormatArgs().length != 0 || !item.getSiblings().isEmpty()) return message;
        String title = itemName(item.getKey());
        if (title == null || title.isEmpty() || title.equals(item.getKey())) return message;
        IChatComponent reply = message.createCopy();
        reply.getSiblings()
                .set(
                        0,
                        new ChatComponentText(title)
                                .setChatStyle(reply.getSiblings().get(0).getChatStyle()));
        return reply;
    }
}
