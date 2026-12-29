package io.github.gtnhqol.server;

import io.github.gtnhqol.bridge.TeamQuery;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.*;

import java.util.*;

/** Counts for one authorized teammate and one request. Never change any source stack. */
final class TeamStock {
    static final class Match {
        final ItemStack item;
        long total, packed;

        Match(ItemStack stack) {
            item = stack;
        }

        IChatComponent message(String owner) {
            IChatComponent name =
                    item.hasDisplayName()
                            ? new ChatComponentText(item.getDisplayName())
                            : new ChatComponentTranslation(item.getUnlocalizedName() + ".name");
            String source = packed > 0 ? " §7[Backpack ×" + packed + "]" : "";
            return new ChatComponentText("§b[QOL] §a" + owner + source + " §7· §f")
                    .appendSibling(name)
                    .appendText(" §6×" + total);
        }
    }

    final Map<String, Match> found = new LinkedHashMap<>();
    private final TeamQuery query;

    TeamStock(TeamQuery query) {
        this.query = query;
    }

    void add(ItemStack stack, boolean inBackpack) {
        if (!query.matches(stack)) return;
        String key =
                Item.getIdFromItem(stack.getItem())
                        + "/"
                        + stack.getItemDamage()
                        + "/"
                        + (stack.hasTagCompound() ? stack.getTagCompound().hashCode() : 0);
        Match hit = found.computeIfAbsent(key, k -> new Match(stack));
        hit.total += stack.stackSize;
        if (inBackpack) hit.packed += stack.stackSize;
    }
}
