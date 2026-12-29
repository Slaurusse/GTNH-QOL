package io.github.gtnhqol.editor;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.common.util.FakePlayer;

import org.apache.logging.log4j.*;

import java.util.UUID;
import java.util.function.BiPredicate;

/** Server installs the policy. Without a bridge, editor access is always denied. */
public final class TeamEditor {
    public static final String MODID = "gtnhqol";
    public static final Logger LOG = LogManager.getLogger("GQOL editor");
    public static BiPredicate<EntityPlayerMP, UUID> policy = (viewer, target) -> false;

    public static boolean allowed(EntityPlayerMP viewer, UUID target) {
        if (viewer == null || target == null || viewer instanceof FakePlayer) return false;
        try {
            return policy.test(viewer, target);
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private TeamEditor() {}
}
