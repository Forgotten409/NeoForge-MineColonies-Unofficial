package com.ldtteam.structurize.client;

import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.storage.rendering.types.BlueprintPreviewData;
import com.ldtteam.structurize.util.BlockInfo;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.model.data.ModelData;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * PORT26.2: ghost preview of a blueprint. draw() (called from the level stage events) only
 * registers the preview; the blocks are submitted during {@code SubmitCustomGeometryEvent}
 * (see {@link #submitPending}) through the vanilla feature-submit pipeline, one frame later.
 * The ghost is drawn with the translucent block sheet (block models themselves, no custom alpha).
 */
public class BlueprintRenderer implements AutoCloseable
{
    private static final long MAX_AGE_NANOS = 250_000_000L;
    private static final int FULL_BRIGHT = 0xF000F0;
    private static final int NO_OVERLAY = 655360;
    private static final int MAX_DISTANCE = 160;
    private static final int[] TINTS = new int[16];

    static
    {
        Arrays.fill(TINTS, -1);
    }

    private record Pending(BlueprintRenderer renderer, BlockPos anchor, long stamp) {}

    private static final Map<String, Pending> PENDING = new ConcurrentHashMap<>();

    List<Entity> entities = List.of();
    private final Blueprint blueprint;
    private record Cached(List<BlockStateModelPart> parts, int[] tints) {}

    private final Map<BlockPos, Cached> partCache = new HashMap<>();
    private GhostGetter getter;
    private static BlockColors colors;
    private List<BlockInfo> visible;

    private BlueprintRenderer(final Blueprint blueprint)
    {
        this.blueprint = blueprint;
    }

    public static BlueprintRenderer buildRendererForBlueprint(final Blueprint blueprint)
    {
        return new BlueprintRenderer(blueprint);
    }

    public void updateBlueprint(final BlueprintPreviewData previewData)
    {
        visible = null;
    }

    public void draw(final BlueprintPreviewData previewData, final BlockPos pos, final RenderLevelStageEvent ctx)
    {
        final Blueprint bp = previewData.getBlueprint();
        if (bp == null)
        {
            return;
        }
        // PORT26.2: once the hut block is really placed at the preview position the ghost is done
        // (the old pipeline relied on the preview being dropped by the placement flow).
        final Minecraft mc = Minecraft.getInstance();
        if (mc.level != null)
        {
            final BlockState atPos = mc.level.getBlockState(pos);
            if (!atPos.isAir())
            {
                final var key = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(atPos.getBlock());
                if (key.getNamespace().equals("minecolonies") && key.getPath().startsWith("blockhut"))
                {
                    return;
                }
            }
        }
        final BlockPos anchor = pos.subtract(bp.getPrimaryBlockOffset());
        PENDING.put(System.identityHashCode(this) + "@" + anchor.asLong(), new Pending(this, anchor, System.nanoTime()));
    }

    public Map<Object, Exception> drawUnsafe(final BlueprintPreviewData previewData, final BlockPos pos, final RenderLevelStageEvent ctx)
    {
        draw(previewData, pos, ctx);
        return Map.of();
    }

    public void extractInto(final BlueprintPreviewData previewData, final LevelRenderState renderState, final Camera camera, final DeltaTracker deltaTracker) {}

    List<Entity> getEntities()
    {
        return entities;
    }

    @Override
    public void close()
    {
        partCache.clear();
        getter = null;
    }

    /**
     * Called from the SubmitCustomGeometryEvent handler.
     */
    public static void submitPending(final PoseStack poseStack, final SubmitNodeCollector collector)
    {
        if (PENDING.isEmpty())
        {
            return;
        }
        final Minecraft mc = Minecraft.getInstance();
        final Vec3 cam = mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState.pos;
        final long now = System.nanoTime();
        for (final var it = PENDING.entrySet().iterator(); it.hasNext(); )
        {
            final Pending p = it.next().getValue();
            if (now - p.stamp() > MAX_AGE_NANOS)
            {
                it.remove();
                continue;
            }
            try
            {
                p.renderer().submit(poseStack, collector, p.anchor(), cam);
            }
            catch (final RuntimeException e)
            {
                it.remove();
                com.ldtteam.structurize.api.Log.getLogger().error("Blueprint ghost submit failed", e);
            }
        }
    }

    private List<BlockInfo> visibleBlocks()
    {
        if (visible != null)
        {
            return visible;
        }
        final Map<BlockPos, BlockInfo> all = blueprint.getBlockInfoAsMap();
        final List<BlockInfo> out = new ArrayList<>();
        for (final var e : all.entrySet())
        {
            final BlockState s = e.getValue().getState();
            if (s == null || s.isAir() || isPlaceholder(s))
            {
                continue;
            }
            boolean hidden = true;
            for (final Direction d : Direction.values())
            {
                final BlockInfo n = all.get(e.getKey().relative(d));
                if (n == null || n.getState() == null || n.getState().isAir() || isPlaceholder(n.getState()) || !n.getState().canOcclude())
                {
                    hidden = false;
                    break;
                }
            }
            if (!hidden || !s.canOcclude())
            {
                out.add(e.getValue());
            }
        }
        visible = out;
        return out;
    }

    /**
     * Structurize placeholder blocks (tag/fluid/solid substitution...) are editor markers,
     * not real blocks: the old renderer replaced them by air or the real replacement.
     */
    private static boolean isPlaceholder(final BlockState state)
    {
        final String path = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        return path.contains("substitution") || path.contains("placeholder");
    }

    /**
     * Minimal block getter over the blueprint: model data of block entities (Domum materials),
     * biome tints taken from the real world around the ghost.
     */
    private final class GhostGetter implements BlockAndTintGetter
    {
        final Map<BlockPos, BlockInfo> all;
        final Map<BlockPos, ModelData> models = new HashMap<>();
        BlockPos anchor = BlockPos.ZERO;

        GhostGetter(final Map<BlockPos, BlockInfo> all)
        {
            this.all = all;
        }

        @Override
        public CardinalLighting cardinalLighting()
        {
            return BlockAndTintGetter.EMPTY.cardinalLighting();
        }

        @Override
        public LevelLightEngine getLightEngine()
        {
            return BlockAndTintGetter.EMPTY.getLightEngine();
        }

        @Override
        public int getBlockTint(final BlockPos pos, final ColorResolver resolver)
        {
            final Minecraft mc = Minecraft.getInstance();
            final BlockPos w = anchor.offset(pos);
            return resolver.getColor(mc.level.getBiome(w).value(), w.getX(), w.getZ());
        }

        @Override
        public BlockEntity getBlockEntity(final BlockPos pos)
        {
            return null;
        }

        @Override
        public BlockState getBlockState(final BlockPos pos)
        {
            final BlockInfo i = all.get(pos);
            return i == null || i.getState() == null ? net.minecraft.world.level.block.Blocks.AIR.defaultBlockState() : i.getState();
        }

        @Override
        public FluidState getFluidState(final BlockPos pos)
        {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public int getHeight()
        {
            return blueprint.getSizeY();
        }

        @Override
        public int getMinY()
        {
            return 0;
        }

        public ModelData getModelData(final BlockPos pos)
        {
            return models.getOrDefault(pos, ModelData.EMPTY);
        }
    }

    private Cached build(final BlockInfo info, final BlockState state)
    {
        final Minecraft mc = Minecraft.getInstance();
        final BlockPos local = info.getPos();
        if (info.getTileEntityData() != null)
        {
            try
            {
                final BlockEntity be = BlockEntity.loadStatic(local, state, info.getTileEntityData(), blueprint.getRegistryAccess());
                if (be != null)
                {
                    be.setLevel(mc.level);
                    getter.models.put(local, be.getModelData());
                }
            }
            catch (final RuntimeException | LinkageError e)
            {
                // keep default textures for this block
            }
        }
        final List<BlockStateModelPart> parts = new ArrayList<>();
        mc.getModelManager().getBlockStateModelSet().get(state).collectParts(getter, local, state, RandomSource.create(local.asLong()), parts);

        final int[] tints = TINTS.clone();
        if (colors == null)
        {
            colors = BlockColors.createDefault();
        }
        try
        {
            final List<BlockTintSource> sources = colors.getTintSources(state);
            for (int k = 0; k < sources.size() && k < tints.length; k++)
            {
                tints[k] = sources.get(k).colorInWorld(state, getter, local) | 0xFF000000;
            }
        }
        catch (final RuntimeException e)
        {
            // keep white tints
        }
        return new Cached(parts, tints);
    }

    private void submit(final PoseStack poseStack, final SubmitNodeCollector collector, final BlockPos anchor, final Vec3 cam)
    {
        if (getter == null)
        {
            getter = new GhostGetter(blueprint.getBlockInfoAsMap());
        }
        getter.anchor = anchor;
        final var type = Sheets.translucentBlockItemSheet();
        final double maxSq = (double) MAX_DISTANCE * MAX_DISTANCE;
        int created = 0;
        for (final BlockInfo info : visibleBlocks())
        {
            final BlockPos local = info.getPos();
            final double dx = anchor.getX() + local.getX() - cam.x;
            final double dy = anchor.getY() + local.getY() - cam.y;
            final double dz = anchor.getZ() + local.getZ() - cam.z;
            if (dx * dx + dy * dy + dz * dz > maxSq)
            {
                continue;
            }
            Cached c = partCache.get(local);
            if (c == null)
            {
                if (created >= 2000)
                {
                    continue;
                }
                created++;
                try
                {
                    c = build(info, info.getState());
                }
                catch (final RuntimeException e)
                {
                    c = new Cached(List.of(), TINTS);
                }
                partCache.put(local, c);
            }
            if (c.parts().isEmpty())
            {
                continue;
            }
            poseStack.pushPose();
            poseStack.translate(dx, dy, dz);
            collector.submitBlockModel(poseStack, type, c.parts(), c.tints(), FULL_BRIGHT, NO_OVERLAY, 0);
            poseStack.popPose();
        }
    }

    /**
     * Threshold/flag holder referenced by ported code.
     */
    public static class TransparencyHack
    {
        public static final float THRESHOLD = 0.99f;
        protected static boolean applied = false;

        private TransparencyHack()
        {
            throw new IllegalStateException("Utility class");
        }
    }
}
