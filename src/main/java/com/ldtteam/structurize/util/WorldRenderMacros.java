package com.ldtteam.structurize.util;

import com.ldtteam.structurize.api.Log;
import com.ldtteam.structurize.client.BlueprintHandler;
import com.ldtteam.structurize.storage.rendering.types.BlueprintPreviewData;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Quaternionf;

import java.util.Collection;
import java.util.List;

/**
 * PORT26.2 (stage 1): the 26.1.2 overlay renderer drew through MultiBufferSource /
 * RenderBuffers / custom RenderPipelines, all of which were removed or rewritten in 26.2.
 * This version keeps the full public API (so every caller still compiles and the context
 * fields are still filled in) but the actual drawing calls are no-ops for now.
 * The original implementation is kept in the "original" folder next to the sources;
 * stage 2 re-implements the drawing on SubmitNodeCollector#submitCustomGeometry.
 */
public abstract class WorldRenderMacros
{
    // 4 chunks squared
    public static final int MAX_DEBUG_TEXT_RENDER_DIST_SQUARED = Mth.square(4 * 16);
    public static final RenderType LINES = net.minecraft.client.renderer.rendertype.RenderTypes.lines();
    public static final RenderType LINES_WITH_WIDTH = net.minecraft.client.renderer.rendertype.RenderTypes.lines();
    public static final RenderType LINES_WITH_WIDTH_DEPTH_INVERT = net.minecraft.client.renderer.rendertype.RenderTypes.lines();
    public static final RenderType GLINT_LINES = net.minecraft.client.renderer.rendertype.RenderTypes.lines();
    public static final RenderType GLINT_LINES_WITH_WIDTH = net.minecraft.client.renderer.rendertype.RenderTypes.lines();
    public static final RenderType COLORED_TRIANGLES = net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads();
    public static final RenderType COLORED_TRIANGLES_NC_ND = net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads();

    public static final Class<? extends RenderLevelStageEvent> STAGE_FOR_LINES = RenderLevelStageEvent.AfterOpaqueFeatures.class;
    public static final float DEFAULT_LINE_WIDTH = 0.025f;

    public Minecraft mc;
    public RenderLevelStageEvent event;
    public LocalPlayer clientPlayer;
    public PoseStack poseStack;
    public DeltaTracker deltaTracker;
    public ClientLevel clientLevel;
    public ItemStack mainHandItem;
    public Vec3 cameraPosition;
    public Quaternionf cameraOrientation;
    /**
     * In chunks
     */
    public int clientRenderDist;

    /**
     * Call this from event handler
     */
    public void renderWorldLastEvent(final RenderLevelStageEvent e)
    {
        mc = Minecraft.getInstance();
        event = e;
        clientPlayer = mc.player;
        if (clientPlayer == null) // server login phase
        {
            return;
        }

        poseStack = e.getPoseStack();
        deltaTracker = mc.getDeltaTracker();
        clientLevel = mc.level;
        mainHandItem = clientPlayer.getMainHandItem();
        cameraPosition = e.getLevelRenderState().cameraRenderState.pos;
        cameraOrientation = e.getLevelRenderState().cameraRenderState.orientation;
        clientRenderDist = mc.options.renderDistance().get();

        final boolean linesStage = STAGE_FOR_LINES.isInstance(e);
        if (linesStage && e != lastLinesEvent)
        {
            // several contexts (structurize + minecolonies) receive the SAME event instance: only the first resets
            lastLinesEvent = e;
            nextLines = new java.util.ArrayList<>();
            nextBoxes = new java.util.ArrayList<>();
            nextTexts = new java.util.ArrayList<>();
        }
        try
        {
            renderWithinContext(e);
        }
        catch (final Exception | LinkageError error)
        {
            Log.getLogger().error("Structurize world render failed - skipping this frame's overlay rendering", error);
        }
        finally
        {
            if (linesStage)
            {
                currentLines = nextLines;
                currentBoxes = nextBoxes;
                currentTexts = nextTexts;
                linesStamp = System.nanoTime();
            }
        }
    }

    protected abstract void renderWithinContext(RenderLevelStageEvent event);

    public final void pushPoseCameraToPos(final BlockPos pos)
    {
        poseStack.pushPose();
        poseStack.translate(pos.getX() - cameraPosition.x(), pos.getY() - cameraPosition.y(), pos.getZ() - cameraPosition.z());
    }

    public final void popPose()
    {
        poseStack.popPose();
    }

    public void pushShaderMvMatrixFromPose() {}

    public void popShaderMvMatrix() {}

    public final boolean isVisible(final AABB aabb)
    {
        return event.getLevelRenderState().cameraRenderState.cullFrustum.isVisible(aabb);
    }

    public final boolean isVisible(final BlockPos pos)
    {
        return isVisible(pos, pos);
    }

    public final boolean isVisible(final BlockPos posA, final BlockPos posB)
    {
        return isVisible(new AABB(Math.min(posA.getX(), posB.getX()),
            Math.min(posA.getY(), posB.getY()),
            Math.min(posA.getZ(), posB.getZ()),
            Math.max(posA.getX(), posB.getX()) + 1,
            Math.max(posA.getY(), posB.getY()) + 1,
            Math.max(posA.getZ(), posB.getZ()) + 1));
    }

    public final void renderBlueprint(final BlueprintPreviewData blueprint, final BlockPos pos)
    {
        BlueprintHandler.getInstance().draw(blueprint, pos, event);
    }

    public final void renderBlueprint(final BlueprintPreviewData blueprint, final Collection<BlockPos> points)
    {
        BlueprintHandler.getInstance().drawAtListOfPositions(blueprint, points, event);
    }

    // ---- stage 1: drawing is disabled (no-ops) ----

    public final void renderBlackLineBox(final BlockPos posA, final BlockPos posB, final float lineWidth) { renderLineBox(LINES, posA, posB, 0, 0, 0, 255, lineWidth); }

    public final void renderRedGlintLineBox(final BlockPos posA, final BlockPos posB, final float lineWidth) { renderLineBox(LINES, posA, posB, 255, 0, 0, 255, lineWidth); }

    public final void renderWhiteLineBox(final BlockPos posA, final BlockPos posB, final float lineWidth) { renderLineBox(LINES, posA, posB, 255, 255, 255, 255, lineWidth); }

    public final void renderLineAABB(final RenderType renderType, final AABB aabb, final int argbColor, final float lineWidth) { renderLineAABB(renderType, aabb, (argbColor >> 16) & 0xff, (argbColor >> 8) & 0xff, argbColor & 0xff, (argbColor >>> 24) & 0xff, lineWidth); }

    public final void renderLineAABB(final RenderType renderType, final AABB aabb, final int red, final int green, final int blue, final int alpha, final float lineWidth) { renderLineBox(renderType, (float) aabb.minX, (float) aabb.minY, (float) aabb.minZ, (float) aabb.maxX, (float) aabb.maxY, (float) aabb.maxZ, red, green, blue, alpha, lineWidth); }

    public final void renderLineBox(final RenderType renderType, final BlockPos pos, final int argbColor, final float lineWidth) { renderLineBox(renderType, pos, pos, argbColor, lineWidth); }

    public final void renderLineBox(final RenderType renderType, final BlockPos posA, final BlockPos posB, final int argbColor, final float lineWidth) { renderLineBox(renderType, posA, posB, (argbColor >> 16) & 0xff, (argbColor >> 8) & 0xff, argbColor & 0xff, (argbColor >>> 24) & 0xff, lineWidth); }

    public final void renderLineBox(final RenderType renderType, final BlockPos posA, final BlockPos posB,
        final int red, final int green, final int blue, final int alpha, final float lineWidth)
    {
        renderLineBox(renderType, Math.min(posA.getX(), posB.getX()), Math.min(posA.getY(), posB.getY()), Math.min(posA.getZ(), posB.getZ()),
          Math.max(posA.getX(), posB.getX()) + 1, Math.max(posA.getY(), posB.getY()) + 1, Math.max(posA.getZ(), posB.getZ()) + 1,
          red, green, blue, alpha, lineWidth);
    }

    public final void renderLineBox(final RenderType renderType, float minX, float minY, float minZ, float maxX, float maxY, float maxZ,
        final int red, final int green, final int blue, final int alpha, final float lineWidth)
    {
        if (alpha == 0 || nextLines == null)
        {
            return;
        }
        final org.joml.Matrix4f m = new org.joml.Matrix4f(poseStack.last().pose());
        final float[] xs = {minX, maxX};
        final float[] ys = {minY, maxY};
        final float[] zs = {minZ, maxZ};
        final org.joml.Vector3f[] c = new org.joml.Vector3f[8];
        for (int i = 0; i < 8; i++)
        {
            final org.joml.Vector3f v = m.transformPosition(xs[i & 1], ys[(i >> 1) & 1], zs[(i >> 2) & 1], new org.joml.Vector3f());
            c[i] = v.add((float) cameraPosition.x(), (float) cameraPosition.y(), (float) cameraPosition.z());
        }
        final int argb = (alpha << 24) | (red << 16) | (green << 8) | blue;
        final float w = Math.max(2f, lineWidth * 80f);
        final int[][] edges = {{0, 1}, {2, 3}, {4, 5}, {6, 7}, {0, 2}, {1, 3}, {4, 6}, {5, 7}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
        for (final int[] e : edges)
        {
            nextLines.add(new LineSeg(c[e[0]], c[e[1]], argb, w));
        }
    }

    private record LineSeg(org.joml.Vector3f a, org.joml.Vector3f b, int argb, float width) {}

    private record BoxSeg(org.joml.Vector3f[] corners, int argb) {}

    private record TextSeg(org.joml.Vector3f pos, String text, int argb, float scale) {}

    private static java.util.List<BoxSeg> nextBoxes = null;
    private static volatile java.util.List<BoxSeg> currentBoxes = java.util.List.of();
    private static java.util.List<TextSeg> nextTexts = null;
    private static volatile java.util.List<TextSeg> currentTexts = java.util.List.of();

    private org.joml.Vector3f toWorld(final float x, final float y, final float z)
    {
        final org.joml.Vector3f v = new org.joml.Matrix4f(poseStack.last().pose()).transformPosition(x, y, z, new org.joml.Vector3f());
        return v.add((float) cameraPosition.x(), (float) cameraPosition.y(), (float) cameraPosition.z());
    }

    /**
     * Draws a line between two points given in the CURRENT pose's coordinate space.
     */
    public final void renderLine(final float ax, final float ay, final float az, final float bx, final float by, final float bz, final int argb, final float lineWidth)
    {
        if ((argb >>> 24) == 0 || nextLines == null)
        {
            return;
        }
        nextLines.add(new LineSeg(toWorld(ax, ay, az), toWorld(bx, by, bz), argb, Math.max(2f, lineWidth * 80f)));
    }

    /**
     * Draws floating text (always facing the camera) at the origin of the CURRENT pose.
     * {@code scale} is the size of one font pixel in blocks (about 0.014 is readable).
     */
    public final void renderTextAtPose(final String text, final int argb, final float scale)
    {
        if (nextTexts == null || text == null || text.isEmpty())
        {
            return;
        }
        nextTexts.add(new TextSeg(toWorld(0f, 0f, 0f), text, argb | 0xFF000000, scale));
    }

    /**
     * Draws floating text at a world position.
     */
    public final void renderWorldText(final Vec3 worldPos, final String text, final int argb, final float scale)
    {
        if (nextTexts == null || text == null || text.isEmpty())
        {
            return;
        }
        nextTexts.add(new TextSeg(new org.joml.Vector3f((float) worldPos.x, (float) worldPos.y, (float) worldPos.z), text, argb | 0xFF000000, scale));
    }

    private static RenderLevelStageEvent lastLinesEvent = null;
    private static java.util.List<LineSeg> nextLines = null;
    private static volatile java.util.List<LineSeg> currentLines = java.util.List.of();
    private static volatile long linesStamp = 0L;

    /**
     * Called from the SubmitCustomGeometryEvent handler: draws the line boxes recorded during
     * the previous frame's stage event.
     */
    public static void submitLines(final PoseStack stack, final net.minecraft.client.renderer.SubmitNodeCollector collector)
    {
        final java.util.List<LineSeg> lines = currentLines;
        final java.util.List<BoxSeg> boxes = currentBoxes;
        final java.util.List<TextSeg> texts = currentTexts;
        if ((lines.isEmpty() && boxes.isEmpty() && texts.isEmpty()) || System.nanoTime() - linesStamp > 250_000_000L)
        {
            return;
        }
        final Vec3 cam = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.pos;
        stack.pushPose();
        stack.translate(-cam.x, -cam.y, -cam.z);
        try
        {
            if (!boxes.isEmpty())
            {
                collector.submitCustomGeometry(stack, net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads(), (pose, vc) -> {
                    // faces as quads: corner index bit0 = x, bit1 = y, bit2 = z
                    final int[][] faces = {{0, 1, 3, 2}, {4, 6, 7, 5}, {0, 4, 5, 1}, {2, 3, 7, 6}, {0, 2, 6, 4}, {1, 5, 7, 3}};
                    for (final BoxSeg b : boxes)
                    {
                        for (final int[] f : faces)
                        {
                            for (final int idx : f)
                            {
                                final org.joml.Vector3f c = b.corners()[idx];
                                vc.addVertex(pose, c.x, c.y, c.z).setColor(b.argb());
                            }
                        }
                    }
                });
            }
            if (!texts.isEmpty())
            {
                final net.minecraft.client.gui.Font font = Minecraft.getInstance().font;
                final org.joml.Quaternionf orientation = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.orientation;
                for (final TextSeg t : texts)
                {
                    stack.pushPose();
                    stack.translate(t.pos().x, t.pos().y, t.pos().z);
                    stack.mulPose(orientation);
                    stack.scale(t.scale(), -t.scale(), t.scale());
                    final net.minecraft.util.FormattedCharSequence seq = net.minecraft.network.chat.Component.literal(t.text()).getVisualOrderText();
                    collector.submitText(stack, -font.width(seq) / 2.0f, 0.0f, seq, false, net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH, 0xF000F0, t.argb(), 0x60000000, 0);
                    stack.popPose();
                }
            }
            if (lines.isEmpty())
            {
                return;
            }
            collector.submitCustomGeometry(stack, net.minecraft.client.renderer.rendertype.RenderTypes.lines(), (pose, vc) -> {
                for (final LineSeg l : lines)
                {
                    float nx = l.b().x - l.a().x;
                    float ny = l.b().y - l.a().y;
                    float nz = l.b().z - l.a().z;
                    final float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                    if (len > 0)
                    {
                        nx /= len;
                        ny /= len;
                        nz /= len;
                    }
                    vc.addVertex(pose, l.a().x, l.a().y, l.a().z).setColor(l.argb()).setNormal(pose, nx, ny, nz).setLineWidth(l.width());
                    vc.addVertex(pose, l.b().x, l.b().y, l.b().z).setColor(l.argb()).setNormal(pose, nx, ny, nz).setLineWidth(l.width());
                }
            });
        }
        finally
        {
            stack.popPose();
        }
    }

    public final void renderBox(final RenderType renderType, final BlockPos posA, final BlockPos posB, final int argbColor)
    {
        if ((argbColor >>> 24) == 0 || nextBoxes == null)
        {
            return;
        }
        final float x0 = Math.min(posA.getX(), posB.getX());
        final float y0 = Math.min(posA.getY(), posB.getY());
        final float z0 = Math.min(posA.getZ(), posB.getZ());
        final float x1 = Math.max(posA.getX(), posB.getX()) + 1;
        final float y1 = Math.max(posA.getY(), posB.getY()) + 1;
        final float z1 = Math.max(posA.getZ(), posB.getZ()) + 1;
        final float[] xs = {x0, x1};
        final float[] ys = {y0, y1};
        final float[] zs = {z0, z1};
        final org.joml.Vector3f[] c = new org.joml.Vector3f[8];
        for (int i = 0; i < 8; i++)
        {
            c[i] = toWorld(xs[i & 1], ys[(i >> 1) & 1], zs[(i >> 2) & 1]);
        }
        nextBoxes.add(new BoxSeg(c, argbColor));
    }

    public final void renderBox(final RenderType renderType, final BlockPos posA, final BlockPos posB,
        final int red, final int green, final int blue, final int alpha)
    {
        renderBox(renderType, posA, posB, (alpha << 24) | (red << 16) | (green << 8) | blue);
    }

    public final void renderFillRectangle(final int x, final int y, final int z, final int w, final int h, final int argbColor) {}

    public final void renderDebugText(final BlockPos pos, final List<String> text, final boolean forceWhite, final int mergeEveryXListElements) {}

    public final void renderDebugText(final BlockPos renderPos, final BlockPos worldPos, final List<String> text,
        final boolean forceWhite, final int mergeEveryXListElements) {}
}
