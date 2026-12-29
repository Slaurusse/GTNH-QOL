package io.github.gtnhqol.editor.player;

import com.mojang.authlib.GameProfile;

import io.github.gtnhqol.editor.TeamEditor;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayerMP;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PlayerInventoryCommand extends CommandBase {

    @Override
    public String getCommandName() {
        return "afinv";
    }

    @Override
    public List<String> getCommandAliases() {
        return Collections.singletonList("/afinv");
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return sender instanceof EntityPlayerMP;
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "ui.gtnhqol.editor.usage";
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (args.length != 1) throw new WrongUsageException(getCommandUsage(sender));
        GameProfile profile = PlayerProfiles.find(args[0]);
        if (profile == null
                || !TeamEditor.allowed(getCommandSenderAsPlayer(sender), profile.getId()))
            throw new net.minecraft.command.CommandException("ui.gtnhqol.editor.denied");
        InventoryEditors.INSTANCE.open(getCommandSenderAsPlayer(sender), profile, null);
        PlayerCommandMessages.send(
                sender,
                "ui.gtnhqol.editor.opened",
                PlayerCommandMessages.value(
                        profile.getName(), net.minecraft.util.EnumChatFormatting.AQUA));
    }

    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args.length != 1) return null;
        List<String> names = new ArrayList<>();
        for (GameProfile profile : PlayerProfiles.existing())
            if (sender instanceof EntityPlayerMP
                    && TeamEditor.allowed((EntityPlayerMP) sender, profile.getId())
                    && !InventoryEditors.isSelf((EntityPlayerMP) sender, profile))
                names.add(profile.getName());
        return getListOfStringsMatchingLastWord(args, names.toArray(new String[0]));
    }
}
