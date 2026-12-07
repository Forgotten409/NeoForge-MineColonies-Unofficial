package com.minecolonies.core.client.hud;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Editor for the builder resources HUD: drag to move, mouse wheel to resize, right click to reset.
 */
public class BuilderResourceHudScreen extends Screen
{
    private boolean dragging = false;
    private double  grabX;
    private double  grabY;

    public BuilderResourceHudScreen()
    {
        super(Component.translatable("minecolonies_hud.title"));
    }

    @Override
    public void extractRenderState(final GuiGraphicsExtractor g, final int mouseX, final int mouseY, final float partialTick)
    {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        g.centeredText(this.font, Component.translatable("minecolonies_hud.hint"), this.width / 2, 10, 0xFFFFFFFF);

        java.util.List<BuilderResourceHud.Snapshot> s = BuilderResourceHud.current();
        if (s == null)
        {
            s = BuilderResourceHud.sample();
        }
        final boolean wasEnabled = BuilderResourceHud.enabled;
        BuilderResourceHud.enabled = true;
        BuilderResourceHud.draw(g, this.font, s, mouseX, mouseY, false);
        BuilderResourceHud.enabled = wasEnabled;

        final int[] b = BuilderResourceHud.lastBounds;
        g.outline(b[0] - 1, b[1] - 1, b[2] + 2, b[3] + 2, 0xFFFFFF55);
    }

    @Override
    public boolean mouseClicked(final MouseButtonEvent event, final boolean doubleClick)
    {
        if (event.button() == 1)
        {
            BuilderResourceHud.reset();
            return true;
        }
        final int[] b = BuilderResourceHud.lastBounds;
        if (event.x() >= b[0] && event.x() <= b[0] + b[2] && event.y() >= b[1] && event.y() <= b[1] + b[3])
        {
            dragging = true;
            grabX = event.x() - b[0];
            grabY = event.y() - b[1];
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(final MouseButtonEvent event, final double dx, final double dy)
    {
        if (dragging)
        {
            BuilderResourceHud.posX = (float) ((event.x() - grabX) / this.width);
            BuilderResourceHud.posY = (float) ((event.y() - grabY) / this.height);
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(final MouseButtonEvent event)
    {
        dragging = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(final double mx, final double my, final double scrollX, final double scrollY)
    {
        BuilderResourceHud.scale = (float) Math.max(0.5d, Math.min(3.0d, BuilderResourceHud.scale + scrollY * 0.1d));
        return true;
    }

    @Override
    public void removed()
    {
        BuilderResourceHud.save();
        super.removed();
    }

    @Override
    public boolean isPauseScreen()
    {
        return false;
    }
}
