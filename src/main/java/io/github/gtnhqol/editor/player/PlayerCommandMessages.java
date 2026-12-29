package io.github.gtnhqol.editor.player;

import net.minecraft.command.ICommandSender;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;

final class PlayerCommandMessages {

    private PlayerCommandMessages() {}

    static IChatComponent value(Object text, EnumChatFormatting color) {
        return new ChatComponentText(String.valueOf(text))
                .setChatStyle(new ChatStyle().setColor(color));
    }

    static void send(ICommandSender sender, String key, Object... args) {
        IChatComponent message = value("[QOL] ", EnumChatFormatting.RED);
        message.appendSibling(
                new ChatComponentTranslation(key, args)
                        .setChatStyle(new ChatStyle().setColor(EnumChatFormatting.GRAY)));
        sender.addChatMessage(message);
    }
}
