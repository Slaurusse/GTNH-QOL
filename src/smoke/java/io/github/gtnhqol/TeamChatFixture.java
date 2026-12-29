package io.github.gtnhqol;

import static io.github.gtnhqol.PlanTest.assertTrue;

import io.netty.buffer.Unpooled;

import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.S02PacketChat;
import net.minecraft.util.*;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.common.MinecraftForge;

import java.io.IOException;
import java.util.*;

/** Reproduce the unmodified bridge response and Minecraft's actual chat serializer. */
final class TeamChatFixture {
    private static final String PREFIX = "§b[QOL] §aPlayer_1 §7· §f", SUFFIX = " §6×10";
    private static final String KEY = "gt.blockmachines.wire.copper.01.name";

    private static void gameLabel(String name) throws IOException {
        String text = "qol.fixture.wire=" + name + "\n";
        StringTranslate.inject(
                new java.io.ByteArrayInputStream(
                        text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private static IChatComponent receive(IChatComponent title) throws IOException {
        return receiveLine(new ChatComponentText(PREFIX).appendSibling(title).appendText(SUFFIX));
    }

    private static IChatComponent receiveLine(IChatComponent line) throws IOException {
        S02PacketChat packet = new S02PacketChat(line);
        PacketBuffer b = new PacketBuffer(Unpooled.buffer());
        try {
            packet.writePacketData(b);
            S02PacketChat read = new S02PacketChat();
            read.readPacketData(b);
            ClientChatReceivedEvent event = new ClientChatReceivedEvent(read.func_148915_c());
            assertTrue(!MinecraftForge.EVENT_BUS.post(event));
            return event.message;
        } finally {
            b.release();
        }
    }

    static void check(BaseLink link) {
        Item wire =
                new Item() {
                    @Override
                    public String getUnlocalizedName(ItemStack stack) {
                        return "gt.blockmachines.wire.copper.01";
                    }

                    @Override
                    public String getItemStackDisplayName(ItemStack stack) {
                        return stack.getItemDamage() == 0
                                ? "§b" + StatCollector.translateToLocal("qol.fixture.wire")
                                : "Другая деталь";
                    }
                };
        ItemStack copper = new ItemStack(wire), vanilla = new ItemStack(Items.iron_ingot);
        TeamChat previous = link.teamChat;
        try {
            gameLabel("1x Copper Wire");
            link.teamChat = new TeamChat(Arrays.asList(copper, vanilla));
            IChatComponent line = io.github.gtnhqol.server.TeamStockFixture.check(vanilla);
            boolean ru = Lang.russian();
            try {
                for (String lang : Arrays.asList("en_US", "ru_RU")) {
                    Lang.select(lang);
                    assertTrue(
                            receive(new ChatComponentTranslation(KEY))
                                    .getUnformattedText()
                                    .contains("1x Copper Wire"));
                    String translated = receiveLine(line).getUnformattedText();
                    assertTrue(
                            translated.contains("[" + Lang.t("team.packed") + " ×10]")
                                    && translated.contains(Plan.label(vanilla))
                                    && translated.endsWith("§6×11"));
                }
                Lang.select("en_US");
                gameLabel("1x Медный провод");
                assertTrue(
                        receive(new ChatComponentTranslation(KEY))
                                .getUnformattedText()
                                .contains("1x Медный провод"));
                System.out.println("QOL_GAME_ITEM_LANGUAGE_INDEPENDENT_OF_UI_PASSED");
            } finally {
                Lang.select(ru ? "ru_RU" : "en_US");
            }
            System.out.println("QOL_BACKPACK_TEAM_TOTAL_AND_LOCALIZED_COUNT_PASSED");
            IChatComponent result = receive(new ChatComponentTranslation(KEY));
            assertTrue((PREFIX + "1x Медный провод" + SUFFIX).equals(result.getUnformattedText()));
            assertTrue(result.getSiblings().get(0) instanceof ChatComponentText);
            assertTrue(
                    (PREFIX + Plan.label(vanilla) + SUFFIX)
                            .equals(
                                    receive(
                                                    new ChatComponentTranslation(
                                                            vanilla.getUnlocalizedName() + ".name"))
                                            .getUnformattedText()));
            assertTrue(
                    (PREFIX + "Мой провод" + SUFFIX)
                            .equals(
                                    receive(new ChatComponentText("Мой провод"))
                                            .getUnformattedText()));
            assertTrue(
                    receive(new ChatComponentTranslation("other.machine.name")).getSiblings().get(0)
                            instanceof ChatComponentTranslation);
            IChatComponent unrelated =
                    new ChatComponentText("Player_1: ")
                            .appendSibling(new ChatComponentTranslation(KEY))
                            .appendText(SUFFIX);
            assertTrue(link.teamChat.localize(unrelated) == unrelated);
            link.teamChat = new TeamChat(Arrays.asList(copper, new ItemStack(wire, 1, 1)));
            assertTrue(
                    receive(new ChatComponentTranslation(KEY)).getSiblings().get(0)
                            instanceof ChatComponentTranslation);
            link.forgetRoster();
            assertTrue(
                    receive(new ChatComponentTranslation(KEY)).getSiblings().get(0)
                            instanceof ChatComponentTranslation);
            System.out.println("QOL_LOCAL_TEAM_ITEM_S02_CHAT_PASSED");
        } catch (IOException e) {
            throw new AssertionError(e);
        } finally {
            link.teamChat = previous;
        }
    }
}
