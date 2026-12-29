package io.github.gtnhqol.server;

import io.github.gtnhqol.bridge.TeamQuery;
import io.github.gtnhqol.editor.player.BackpackFixture;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IChatComponent;

import java.util.*;

public final class TeamStockFixture {
    public static IChatComponent check(ItemStack iron) {
        TeamQuery query = TeamQuery.read(TeamQuery.make(Collections.singletonList(iron)).payload());
        TeamStock stock = new TeamStock(query);
        stock.add(iron, false);
        for (ItemStack item : BackpackFixture.contents()) stock.add(item, true);
        stock.add(new ItemStack(Items.diamond, 40), true);
        ItemStack named = iron.copy();
        named.setStackDisplayName("Private");
        stock.add(named, true);
        TeamStock.Match hit = stock.found.values().iterator().next();
        if (stock.found.size() != 1 || hit.packed != 10 || hit.total != 11 || iron.stackSize != 1)
            throw new AssertionError();
        return hit.message("Player_1");
    }
}
