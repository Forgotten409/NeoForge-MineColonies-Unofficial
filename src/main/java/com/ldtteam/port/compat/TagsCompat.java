package com.ldtteam.port.compat;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

/** PORT26.2: tag constants that no longer exist in ItemTags/BlockTags (the data tags still do). */
public final class TagsCompat
{
    public static final TagKey<Item>  ITEM_FLOWERS       = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("minecraft", "flowers"));
    public static final TagKey<Item>  ITEM_SMALL_FLOWERS = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("minecraft", "small_flowers"));
    public static final TagKey<Block> BLOCK_SAPLINGS     = TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("minecraft", "saplings"));

    private TagsCompat() {}
}
