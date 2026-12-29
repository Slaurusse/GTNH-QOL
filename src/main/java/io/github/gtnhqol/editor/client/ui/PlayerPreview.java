package io.github.gtnhqol.editor.client.ui;

import com.cleanroommc.modularui.screen.viewport.ModularGuiContext;
import com.cleanroommc.modularui.theme.WidgetThemeEntry;
import com.cleanroommc.modularui.widget.Widget;
import com.mojang.authlib.GameProfile;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

import io.github.gtnhqol.editor.client.SkinModels;
import io.github.gtnhqol.editor.client.SkinProfiles;
import io.github.gtnhqol.editor.player.PreviewLayers;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.Supplier;

/** A detached render entity: cursor tracking never changes the real player's pose or equipment. */
@SideOnly(Side.CLIENT)
public final class PlayerPreview extends Widget<PlayerPreview> {

    private final EntityOtherPlayerMP avatar;
    private final Supplier<NBTTagCompound> equipment;
    private NBTTagCompound shown;
    private float lookX, lookY;
    private long lastFrame;

    public PlayerPreview(GameProfile profile, Supplier<NBTTagCompound> equipment) {
        this.equipment = equipment;
        Minecraft mc = Minecraft.getMinecraft();
        UUID renderId =
                UUID.nameUUIDFromBytes(
                        ("gqol.preview:" + profile.getId()).getBytes(StandardCharsets.UTF_8));
        class PreviewPlayer extends EntityOtherPlayerMP implements SkinModels.Source {

            PreviewPlayer() {
                super(mc.theWorld, profile);
            }

            @Override
            public UUID getUniqueID() {
                return renderId;
            }

            @Override
            public String getCommandSenderName() {
                return "GQOLPreview_" + renderId;
            }

            private AbstractClientPlayer livePlayer() {
                for (Object entry : mc.theWorld.playerEntities) {
                    EntityPlayer live = (EntityPlayer) entry;
                    if (live.getUniqueID().equals(profile.getId())
                            && live instanceof AbstractClientPlayer)
                        return (AbstractClientPlayer) live;
                }
                return null;
            }

            @Override
            public Boolean skinModel() {
                AbstractClientPlayer live = livePlayer();
                if (live != null) {
                    live.getLocationSkin(); // Initializes the native default model when no
                    // texture has arrived yet.
                    return SkinModels.model(live);
                }
                ResourceLocation nativeSkin = super.getLocationSkin();
                return SkinProfiles.isDefaultSkin(nativeSkin)
                                && !profile.getProperties().containsKey("textures")
                        ? SkinProfiles.model(profile.getName())
                        : null;
            }

            @Override
            public ResourceLocation getLocationSkin() {
                AbstractClientPlayer live = livePlayer();
                if (live != null) return live.getLocationSkin();
                // Do not let SSB's native default getter reset the selected Alex arms during
                // texture binding.
                if (!super.func_152123_o() && !profile.getProperties().containsKey("textures")) {
                    ResourceLocation skin = SkinProfiles.location(profile.getName());
                    if (skin != null) return skin;
                }
                ResourceLocation nativeSkin = super.getLocationSkin();
                if (!SkinProfiles.isDefaultSkin(nativeSkin)
                        || profile.getProperties().containsKey("textures")) return nativeSkin;
                ResourceLocation skin = SkinProfiles.location(profile.getName());
                return skin == null ? nativeSkin : skin;
            }
        }
        avatar = new PreviewPlayer();
    }

    public void dispose() {
        PreviewLayers.dispose(avatar);
    }

    @Override
    public void draw(ModularGuiContext context, WidgetThemeEntry<?> theme) {
        int w = getArea().width, h = getArea().height;
        if (w < 36 || h < 70) return;
        UiTheme.card(w, h, false);
        NBTTagCompound current = equipment.get();
        if (current != null && !current.equals(shown)) {
            for (int i = 0; i <= 4; i++)
                avatar.setCurrentItemOrArmor(
                        i, ItemStack.loadItemStackFromNBT(current.getCompoundTag("" + i)));
            shown = (NBTTagCompound) current.copy();
            PreviewLayers.update(avatar, current);
        }
        int scale = Math.min(39, Math.min((h - 20) / 2, w / 2));
        int center = w / 2, feet = Math.min(h - 12, scale * 2 + 12);
        long now = System.nanoTime();
        float elapsed = lastFrame == 0 ? 0.016F : Math.min(0.1F, (now - lastFrame) / 1000000000F);
        lastFrame = now;
        float smoothing = 1F - (float) Math.exp(-elapsed / 0.08F);
        lookX += (Math.max(-40, Math.min(40, center - context.getMouseX())) - lookX) * smoothing;
        lookY +=
                (Math.max(-30, Math.min(30, feet - scale * 1.6F - context.getMouseY())) - lookY)
                        * smoothing;
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushMatrix();
        float oldView = RenderManager.instance.playerViewY;
        EntityLivingBase oldLiving = RenderManager.instance.livingPlayer;
        float oldLightX = OpenGlHelper.lastBrightnessX, oldLightY = OpenGlHelper.lastBrightnessY;
        try {
            Minecraft mc = Minecraft.getMinecraft();
            int factor =
                    new ScaledResolution(mc, mc.displayWidth, mc.displayHeight).getScaleFactor();
            int sx = context.transformX(0, 0), sy = context.transformY(0, 0);
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor(
                    sx * factor, mc.displayHeight - (sy + h) * factor, w * factor, h * factor);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(true);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            GL11.glClearDepth(1);
            GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
            RenderManager.instance.livingPlayer = avatar;
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
            GuiInventory.func_147046_a(center, feet, scale, lookX, lookY, avatar);
        } finally {
            RenderManager.instance.playerViewY = oldView;
            RenderManager.instance.livingPlayer = oldLiving;
            OpenGlHelper.setLightmapTextureCoords(
                    OpenGlHelper.lightmapTexUnit, oldLightX, oldLightY);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }
}
