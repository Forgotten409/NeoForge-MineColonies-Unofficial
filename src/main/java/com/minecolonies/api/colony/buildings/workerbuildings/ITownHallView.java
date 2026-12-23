package com.minecolonies.api.colony.buildings.workerbuildings;

import com.minecolonies.api.colony.buildings.views.IBuildingView;
import com.minecolonies.api.colony.colonyEvents.descriptions.IColonyEventDescription;
import com.minecolonies.api.colony.permissions.PermissionEvent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import java.util.List;

public interface ITownHallView extends IBuildingView
{
    /**
     * Get a list of permission events.
     *
     * @return a copy of the list of events.
     */
    List<PermissionEvent> getPermissionEvents();

    /**
     * Gets a list if colony events.
     * 
     * @return a copy of the list of events.
     */
    List<IColonyEventDescription> getColonyEvents();

    /**
     * Check if the player can use the teleport command.
     *
     * @return true if so.
     */
    boolean canPlayerUseTP();

    /**
     * Getter for the mapdata.
     * @return the original list.
     */
    List<MapEntry> getMapDataList();

    public record MapEntry(MapId mapId, MapItemSavedData mapData)
    {
        public static final StreamCodec<RegistryFriendlyByteBuf, MapEntry> STREAM_CODEC =
            StreamCodec.composite(MapId.STREAM_CODEC,
                MapEntry::mapId,
                // PORT26: MapItemSavedData#save/load removed -> codec round-trip through NBT
                StreamCodec.of(MapEntry::writeMapData, MapEntry::readMapData),
                MapEntry::mapData,
                MapEntry::new);

        private static void writeMapData(final RegistryFriendlyByteBuf buf, final MapItemSavedData data)
        {
            final var ops = buf.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
            final CompoundTag tag = MapItemSavedData.CODEC.encodeStart(ops, data)
                                      .result()
                                      .map(t -> (CompoundTag) t)
                                      .orElseGet(CompoundTag::new);
            // PORT26 FIX (town hall / hut block: "Ce bloc manque à sa construction initiale"): the previous
            // version built the tag but never wrote it to the buffer (the encoder lambda result is discarded),
            // so the client read past the end of the packet ("fieldSize is too long"), the whole town hall view
            // failed to decode and the hut block had no building view on the client.
            buf.writeNbt(tag);
        }

        private static MapItemSavedData readMapData(final RegistryFriendlyByteBuf buf)
        {
            final var ops = buf.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
            return MapItemSavedData.CODEC.parse(ops, buf.readNbt())
                     .result()
                     .orElse(null);
        }
    }
}
