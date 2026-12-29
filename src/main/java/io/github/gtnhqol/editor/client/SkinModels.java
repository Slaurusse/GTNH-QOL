package io.github.gtnhqol.editor.client;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;

import io.github.gtnhqol.editor.TeamEditor;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.client.event.RenderLivingEvent;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.WeakHashMap;

/** Optional Simple Skin Backport bridge; native profile state is restored after each render. */
public final class SkinModels {

    public static final SkinModels INSTANCE = new SkinModels();
    private final Map<EntityPlayer, Deque<Scope>> scopes = new WeakHashMap<>();
    private Class<?> arms;
    private Method getSlim, setSlim;
    private boolean failed;

    public interface Source {

        /** Null keeps the renderer's normal profile/default model. */
        Boolean skinModel();
    }

    private SkinModels() {
        try {
            arms = Class.forName("roadhog360.simpleskinbackport.ducks.IArmsState");
            getSlim = arms.getMethod("ssb$isSlim");
            setSlim = arms.getMethod("ssb$setSlim", boolean.class);
        } catch (ClassNotFoundException ignored) {
            // Vanilla rendering remains available when the optional backport is absent.
        } catch (ReflectiveOperationException e) {
            failure(e);
        }
    }

    public static Boolean model(EntityPlayer player) {
        if (!INSTANCE.supports(player)) return null;
        try {
            return (Boolean) INSTANCE.getSlim.invoke(player);
        } catch (ReflectiveOperationException e) {
            INSTANCE.failure(e);
            return null;
        }
    }

    private boolean supports(Object player) {
        return !failed && arms != null && arms.isInstance(player);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void before(RenderLivingEvent.Pre event) {
        if (!(event.entity instanceof Source) || !supports(event.entity)) return;
        EntityPlayer player = (EntityPlayer) event.entity;
        Boolean selected = ((Source) player).skinModel();
        Boolean original = selected == null ? null : model(player);
        scopes.computeIfAbsent(player, ignored -> new ArrayDeque<>()).push(new Scope(original));
        if (original != null) apply(player, selected);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void canceled(RenderLivingEvent.Pre event) {
        if (event.isCanceled()) restore(event.entity);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void after(RenderLivingEvent.Post event) {
        restore(event.entity);
    }

    private void restore(Object entity) {
        Deque<Scope> stack = scopes.get(entity);
        if (stack == null || stack.isEmpty()) return;
        Boolean original = stack.pop().original;
        if (stack.isEmpty()) scopes.remove(entity);
        if (original != null) apply((EntityPlayer) entity, original);
    }

    private void apply(EntityPlayer player, boolean slim) {
        if (failed) return;
        try {
            setSlim.invoke(player, slim);
        } catch (ReflectiveOperationException e) {
            failure(e);
        }
    }

    private void failure(ReflectiveOperationException error) {
        if (!failed)
            TeamEditor.LOG.warn("Could not apply Simple Skin Backport arm metadata", error);
        failed = true;
    }

    private static final class Scope {

        final Boolean original;

        Scope(Boolean original) {
            this.original = original;
        }
    }
}
