package com.minecolonies.core.client.hud;

import com.minecolonies.api.colony.buildings.views.IBuildingView;
import com.minecolonies.api.items.component.BuildingId;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.api.util.ItemStackUtils;
import com.minecolonies.core.colony.buildings.moduleviews.BuildingResourcesModuleView;
import com.minecolonies.core.colony.buildings.utils.BuildingBuilderResource;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingBuilder;
import com.minecolonies.core.items.ItemResourceScroll;
import com.minecolonies.core.network.messages.server.colony.building.MarkBuildingDirtyMessage;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.GuiLayer;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;

/**
 * Permanent on-screen list of the resources a builder still needs. Shown while a linked resource
 * scroll is anywhere in the player's inventory. Position and size are adjustable in game
 * (see {@link BuilderResourceHudScreen}) and saved in config/minecolonies_resource_hud.properties.
 */
public final class BuilderResourceHud
{
    private static final String NS = "minecolonies_hud";

    private static final KeyMapping.Category CATEGORY = new KeyMapping.Category(Identifier.fromNamespaceAndPath(NS, "hud"));
    private static final KeyMapping          OPEN_KEY = new KeyMapping("key." + NS + ".open", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, CATEGORY);
    private static final KeyMapping          TOGGLE_KEY = new KeyMapping("key." + NS + ".toggle", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), CATEGORY);

    private static final int ROW_H = 18;
    private static final int PAD   = 4;

    // ---- config (x/y are fractions of the screen, so they survive GUI-scale changes) ----
    static boolean enabled = true;
    static float   posX    = 0.01f;
    static float   posY    = 0.30f;
    static float   scale   = 1.0f;
    static int     maxRows = 12;

    /** One resource line. */
    record Row(ItemStack stack, Component name, int have, int need, int missing, int color) {}

    /** What is displayed. */
    record Snapshot(String header, List<Row> rows) {}

    private static volatile List<Snapshot> snapshot = null;
    private static int tickCounter = 0;

    /** Last drawn bounds in GUI pixels: x, y, w, h (already scaled). */
    static int[] lastBounds = new int[] {0, 0, 0, 0};

    private static final BuilderResourceHud INSTANCE = new BuilderResourceHud();

    private BuilderResourceHud() {}

    public static void init(final IEventBus modBus)
    {
        load();
        modBus.addListener(BuilderResourceHud::onRegisterLayers);
        modBus.addListener(BuilderResourceHud::onRegisterKeys);
        NeoForge.EVENT_BUS.register(INSTANCE);
    }

    private static void onRegisterLayers(final RegisterGuiLayersEvent event)
    {
        event.registerAboveAll(Identifier.fromNamespaceAndPath(NS, "builder_resources"), (GuiLayer) BuilderResourceHud::renderLayer);
    }

    private static void onRegisterKeys(final RegisterKeyMappingsEvent event)
    {
        event.registerCategory(CATEGORY);
        event.register(OPEN_KEY);
        event.register(TOGGLE_KEY);
    }

    // ------------------------------------------------------------------ data

    @SubscribeEvent
    public void onClientTick(final ClientTickEvent.Post event)
    {
        final Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null)
        {
            snapshot = null;
            return;
        }

        while (TOGGLE_KEY.consumeClick())
        {
            enabled = !enabled;
            save();
        }
        while (OPEN_KEY.consumeClick())
        {
            if (mc.gui.screen() == null)
            {
                mc.gui.setScreen(new BuilderResourceHudScreen());
            }
        }

        tickCounter++;
        if (tickCounter % 10 == 0)
        {
            try
            {
                refresh(mc, tickCounter % 100 == 0);
            }
            catch (final Throwable t)
            {
                snapshot = null;
            }
        }
    }

    private static List<BuildingBuilder.View> findBuilders(final Player player)
    {
        final List<BuildingBuilder.View> result = new ArrayList<>();
        final Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++)
        {
            final ItemStack s = inv.getItem(i);
            if (!s.isEmpty() && s.getItem() instanceof ItemResourceScroll)
            {
                final IBuildingView view = BuildingId.readBuildingViewFromItemStack(s);
                if (view instanceof final BuildingBuilder.View builder)
                {
                    boolean known = false;
                    for (final BuildingBuilder.View other : result)
                    {
                        if (other.getID().equals(builder.getID()))
                        {
                            known = true;
                            break;
                        }
                    }
                    if (!known)
                    {
                        result.add(builder);
                    }
                }
            }
        }
        return result;
    }

    private static void refresh(final Minecraft mc, final boolean askServer)
    {
        final List<Snapshot> out = new ArrayList<>();
        for (final BuildingBuilder.View builder : findBuilders(mc.player))
        {
            if (askServer)
            {
                new MarkBuildingDirtyMessage(builder).sendToServer();
            }
            final Snapshot snap = buildSnapshot(mc, builder);
            if (snap != null)
            {
                out.add(snap);
            }
        }
        snapshot = out.isEmpty() ? null : out;
    }

    private static Snapshot buildSnapshot(final Minecraft mc, final BuildingBuilder.View builder)
    {
        final BuildingResourcesModuleView module = builder.getModuleViewByType(BuildingResourcesModuleView.class);
        if (module == null)
        {
            return null;
        }

        final List<BuildingBuilderResource> list = new ArrayList<>(module.getResources().values());
        list.removeIf(r -> r.getAmount() - r.getAvailable() <= 0);
        for (final BuildingBuilderResource r : list)
        {
            final int onPlayer = mc.player.isCreative()
                                   ? r.getAmount()
                                   : InventoryUtils.getItemCountInItemHandler(new InvWrapper(mc.player.getInventory()),
                                     stack -> !ItemStackUtils.isEmpty(stack) && ItemStackUtils.compareItemStacksIgnoreStackSize(stack, r.getItemStack()));
            r.setPlayerAmount(onPlayer);
        }
        // resources the player already carries in full go to the bottom; inside each group, biggest need first
        list.sort(Comparator.<BuildingBuilderResource>comparingInt(r -> r.getMissingFromPlayer() >= 0 ? 1 : 0)
                    .thenComparing(Comparator.comparingInt((BuildingBuilderResource r) -> r.getAmount() - r.getAvailable()).reversed()));

        final List<Row> rows = new ArrayList<>();
        for (final BuildingBuilderResource r : list)
        {
            final int missing = r.getMissingFromPlayer();
            final int color;
            switch (r.getAvailabilityStatus())
            {
                case DONT_HAVE:
                    color = 0xFFFF5555;
                    break;
                case NEED_MORE:
                    color = 0xFFFFAA00;
                    break;
                case HAVE_ENOUGH:
                    color = 0xFF55FF55;
                    break;
                default:
                    color = 0xFFFFFFFF;
                    break;
            }
            final ItemStack st = r.getItemStack().copy();
            st.setCount(1);
            rows.add(new Row(st, st.getHoverName(), r.getAvailable(), r.getAmount(), missing, color));
        }

        String name = builder.getWorkerName();
        if (name == null || name.isBlank())
        {
            name = Component.translatable(NS + ".title").getString();
        }
        return new Snapshot(name + "  " + module.getProgress() + "%", rows);
    }

    // ------------------------------------------------------------------ drawing

    private static void renderLayer(final GuiGraphicsExtractor g, final DeltaTracker dt)
    {
        final Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.player == null || mc.font == null)
        {
            return;
        }
        if (mc.gui.screen() instanceof BuilderResourceHudScreen)
        {
            return; // the editor draws it itself
        }
        final List<Snapshot> s = snapshot;
        if (s == null)
        {
            return;
        }

        if (mc.gui.screen() != null)
        {
            return; // while a screen is open the HUD is drawn on top of it (see onScreenRenderPost)
        }
        draw(g, mc.font, s, -1, -1, false);
    }

    /** Draws the HUD above any open screen (inventory, crafting table...) so it is not dimmed. */
    @SubscribeEvent
    public void onScreenRenderPost(final ScreenEvent.Render.Post event)
    {
        final Minecraft mc = Minecraft.getInstance();
        final List<Snapshot> s = snapshot;
        if (!enabled || s == null || mc.player == null || mc.font == null || event.getScreen() instanceof BuilderResourceHudScreen)
        {
            return;
        }
        final GuiGraphicsExtractor g = event.getGuiGraphics();
        g.nextStratum();
        if (draw(g, mc.font, s, event.getMouseX(), event.getMouseY(), true))
        {
            // This event fires after the screen has already flushed its own deferred tooltip, and the tooltip
            // queued above would only be consumed by the next frame's graphics object (so it was never shown).
            // Flush it right now so the item tooltip appears above everything else.
            g.extractDeferredElements(event.getMouseX(), event.getMouseY(), event.getPartialTick());
        }
    }

    /**
     * Draws one panel per builder, stacked vertically; the combined bounds are stored in {@link #lastBounds}.
     * When {@code tooltips} is true and the mouse is over a row, the item tooltip is shown.
     */
    static boolean draw(final GuiGraphicsExtractor g, final Font font, final List<Snapshot> panels, final int mx, final int my, final boolean tooltips)
    {
        final int gap = 4;
        final int n = panels.size();
        final int[] w = new int[n];
        final int[] h = new int[n];
        final int[] rowCount = new int[n];
        final List<List<String>> allTexts = new ArrayList<>();
        final String[] more = new String[n];
        int totalW = 0;
        int totalH = 0;
        for (int p = 0; p < n; p++)
        {
            final Snapshot s = panels.get(p);
            rowCount[p] = Math.min(s.rows().size(), maxRows);
            final int extra = s.rows().size() - rowCount[p];
            int pw = font.width(s.header());
            final List<String> texts = new ArrayList<>();
            for (int i = 0; i < rowCount[p]; i++)
            {
                final Row r = s.rows().get(i);
                final String t = r.name().getString() + "  " + (r.missing() < 0 ? r.missing() + "  " : "") + r.have() + "/" + r.need();
                texts.add(t);
                pw = Math.max(pw, 20 + font.width(t));
            }
            allTexts.add(texts);
            if (extra > 0)
            {
                more[p] = Component.translatable(NS + ".more", extra).getString();
                pw = Math.max(pw, font.width(more[p]));
            }
            w[p] = pw + PAD * 2;
            h[p] = PAD * 2 + 12 + rowCount[p] * ROW_H + (extra > 0 ? 12 : 0);
            totalW = Math.max(totalW, w[p]);
            totalH += h[p] + (p > 0 ? gap : 0);
        }

        final int guiW = g.guiWidth();
        final int guiH = g.guiHeight();
        final int sw = Math.round(totalW * scale);
        final int sh = Math.round(totalH * scale);
        final int x = Math.max(0, Math.min(Math.round(posX * guiW), guiW - sw));
        final int y = Math.max(0, Math.min(Math.round(posY * guiH), guiH - sh));
        lastBounds = new int[] {x, y, sw, sh};

        final float lx = (mx - x) / scale;
        final float ly = (my - y) / scale;
        ItemStack hovered = null;

        g.pose().pushMatrix();
        g.pose().translate((float) x, (float) y);
        g.pose().scale(scale, scale);

        int top = 0;
        for (int p = 0; p < n; p++)
        {
            final Snapshot s = panels.get(p);
            g.fill(0, top, w[p], top + h[p], 0x90000000);
            g.text(font, s.header(), PAD, top + PAD, 0xFFFFFFFF);
            int yy = top + PAD + 12;
            for (int i = 0; i < rowCount[p]; i++)
            {
                final Row r = s.rows().get(i);
                g.item(r.stack(), PAD, yy);
                g.text(font, allTexts.get(p).get(i), PAD + 20, yy + 5, r.color());
                if (tooltips && lx >= 0 && lx < w[p] && ly >= yy && ly < yy + ROW_H)
                {
                    hovered = r.stack();
                }
                yy += ROW_H;
            }
            if (more[p] != null)
            {
                g.text(font, more[p], PAD, yy + 2, 0xFFAAAAAA);
            }
            top += h[p] + gap;
        }
        g.pose().popMatrix();

        if (hovered != null)
        {
            g.setTooltipForNextFrame(font, hovered, mx, my);
            return true;
        }
        return false;
    }

    /** Example content for the editor when no scroll is available. */
    static List<Snapshot> sample()
    {
        final List<Row> rows = new ArrayList<>();
        rows.add(new Row(new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.OAK_PLANKS).getHoverName(), 12, 64, -51, 0xFFFF5555));
        rows.add(new Row(new ItemStack(Items.COBBLESTONE), new ItemStack(Items.COBBLESTONE).getHoverName(), 0, 32, -31, 0xFFFFAA00));
        rows.add(new Row(new ItemStack(Items.GLASS), new ItemStack(Items.GLASS).getHoverName(), 3, 8, 0, 0xFF55FF55));
        final List<Snapshot> result = new ArrayList<>();
        result.add(new Snapshot(Component.translatable(NS + ".title").getString() + "  42%", rows));
        result.add(new Snapshot(Component.translatable(NS + ".title").getString() + "  10%", new ArrayList<>(rows.subList(0, 2))));
        return result;
    }

    static List<Snapshot> current()
    {
        return snapshot;
    }

    // ------------------------------------------------------------------ config file

    private static Path file()
    {
        return FMLPaths.CONFIGDIR.get().resolve("minecolonies_resource_hud.properties");
    }

    static void reset()
    {
        enabled = true;
        posX = 0.01f;
        posY = 0.30f;
        scale = 1.0f;
        maxRows = 12;
    }

    static void load()
    {
        final Path f = file();
        if (!Files.exists(f))
        {
            return;
        }
        try (InputStream in = Files.newInputStream(f))
        {
            final Properties p = new Properties();
            p.load(in);
            enabled = Boolean.parseBoolean(p.getProperty("enabled", "true"));
            posX = Float.parseFloat(p.getProperty("x", "0.01"));
            posY = Float.parseFloat(p.getProperty("y", "0.30"));
            scale = Math.max(0.5f, Math.min(3.0f, Float.parseFloat(p.getProperty("scale", "1.0"))));
            maxRows = Math.max(1, Math.min(40, Integer.parseInt(p.getProperty("maxRows", "12"))));
        }
        catch (final IOException | RuntimeException e)
        {
            reset();
        }
    }

    static void save()
    {
        final Properties p = new Properties();
        p.setProperty("enabled", Boolean.toString(enabled));
        p.setProperty("x", Float.toString(posX));
        p.setProperty("y", Float.toString(posY));
        p.setProperty("scale", Float.toString(scale));
        p.setProperty("maxRows", Integer.toString(maxRows));
        try (OutputStream out = Files.newOutputStream(file()))
        {
            p.store(out, "MineColonies builder resources HUD (x/y = fraction of the screen)");
        }
        catch (final IOException ignored)
        {
        }
    }
}
