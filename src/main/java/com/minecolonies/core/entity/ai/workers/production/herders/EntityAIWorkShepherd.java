package com.minecolonies.core.entity.ai.workers.production.herders;

import com.minecolonies.api.entity.ai.statemachine.AITarget;
import com.minecolonies.api.entity.ai.statemachine.states.IAIState;
import com.minecolonies.api.equipment.ModEquipmentTypes;
import com.minecolonies.api.equipment.registry.EquipmentTypeEntry;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.api.util.Utils;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingShepherd;
import com.minecolonies.core.colony.jobs.JobShepherd;
import com.minecolonies.core.util.citizenutils.CitizenItemUtils;
import com.minecolonies.core.network.messages.client.LocalizedParticleEffectMessage;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;


import static com.minecolonies.api.entity.ai.statemachine.states.AIWorkerState.*;
import static com.minecolonies.api.util.constant.Constants.TICKS_SECOND;
import static com.minecolonies.api.util.constant.StatisticsConstants.ITEM_OBTAINED;
import static com.minecolonies.core.colony.buildings.modules.BuildingModules.STATS_MODULE;

/**
 * The AI behind the {@link JobShepherd} for Breeding, Killing and Shearing sheep.
 */
public class EntityAIWorkShepherd extends AbstractEntityAIHerder<JobShepherd, BuildingShepherd>
{
    /**
     * PORT26: Sheep#ITEM_BY_DYE was removed — the color→wool mapping is local now.
     */
    private static final Map<DyeColor, Item> ITEM_BY_DYE = makeItemByDyeMap();

    private static Map<DyeColor, Item> makeItemByDyeMap()
    {
        final Map<DyeColor, Item> map = new EnumMap<>(DyeColor.class);
        map.put(DyeColor.WHITE, Items.WOOL.pick(net.minecraft.world.item.DyeColor.WHITE));
        map.put(DyeColor.ORANGE, Items.WOOL.pick(net.minecraft.world.item.DyeColor.ORANGE));
        map.put(DyeColor.MAGENTA, Items.WOOL.pick(net.minecraft.world.item.DyeColor.MAGENTA));
        map.put(DyeColor.LIGHT_BLUE, Items.WOOL.pick(net.minecraft.world.item.DyeColor.LIGHT_BLUE));
        map.put(DyeColor.YELLOW, Items.WOOL.pick(net.minecraft.world.item.DyeColor.YELLOW));
        map.put(DyeColor.LIME, Items.WOOL.pick(net.minecraft.world.item.DyeColor.LIME));
        map.put(DyeColor.PINK, Items.WOOL.pick(net.minecraft.world.item.DyeColor.PINK));
        map.put(DyeColor.GRAY, Items.WOOL.pick(net.minecraft.world.item.DyeColor.GRAY));
        map.put(DyeColor.LIGHT_GRAY, Items.WOOL.pick(net.minecraft.world.item.DyeColor.LIGHT_GRAY));
        map.put(DyeColor.CYAN, Items.WOOL.pick(net.minecraft.world.item.DyeColor.CYAN));
        map.put(DyeColor.PURPLE, Items.WOOL.pick(net.minecraft.world.item.DyeColor.PURPLE));
        map.put(DyeColor.BLUE, Items.WOOL.pick(net.minecraft.world.item.DyeColor.BLUE));
        map.put(DyeColor.BROWN, Items.WOOL.pick(net.minecraft.world.item.DyeColor.BROWN));
        map.put(DyeColor.GREEN, Items.WOOL.pick(net.minecraft.world.item.DyeColor.GREEN));
        map.put(DyeColor.RED, Items.WOOL.pick(net.minecraft.world.item.DyeColor.RED));
        map.put(DyeColor.BLACK, Items.WOOL.pick(net.minecraft.world.item.DyeColor.BLACK));
        return map;
    }

    /**
     * Constants used for sheep dying calculations.
     */
    private static final int HUNDRED_PERCENT_CHANCE = 100;

    /**
     * Creates the abstract part of the AI. Always use this constructor!
     *
     * @param job the job to fulfill
     */
    public EntityAIWorkShepherd(@NotNull final JobShepherd job)
    {
        super(job);
        super.registerTargets(
          new AITarget(SHEPHERD_SHEAR, this::shearSheep, TICKS_SECOND)
        );
    }

    @NotNull
    @Override
    public List<EquipmentTypeEntry> getExtraToolsNeeded()
    {
        final List<EquipmentTypeEntry> toolsNeeded = super.getExtraToolsNeeded();
        if (building.getSetting(BuildingShepherd.SHEARING).getValue())
        {
            toolsNeeded.add(ModEquipmentTypes.shears.get());
        }
        return toolsNeeded;
    }

    @Override
    public Class<BuildingShepherd> getExpectedBuildingClass()
    {
        return BuildingShepherd.class;
    }

    @Override
    public IAIState decideWhatToDo()
    {
        final IAIState result = super.decideWhatToDo();

        final Sheep shearingSheep = findShearableSheep();

        if (building.getSetting(BuildingShepherd.SHEARING).getValue() && result.equals(START_WORKING) && shearingSheep != null)
        {
            return SHEPHERD_SHEAR;
        }

        worker.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

        return result;
    }

    @Override
    public double getButcheringAttackDamage()
    {
        return Math.max(1.0, getSecondarySkillLevel() / 10.0);
    }

    /**
     * @return a shearable {@link Sheep} or null.
     */
    @Nullable
    private Sheep findShearableSheep()
    {
        return searchForAnimals(a -> a instanceof Sheep sheepie && !sheepie.isSheared() && !sheepie.isBaby())
                 .stream().map(a -> (Sheep) a).findAny().orElse(null);
    }

    /**
     * Shears a sheep, with a chance of dying it!
     *
     * @return The next {@link IAIState}
     */
    private IAIState shearSheep()
    {

        final Sheep sheep = findShearableSheep();

        if (sheep == null)
        {
            return DECIDE;
        }

        if (!equipTool(InteractionHand.MAIN_HAND, ModEquipmentTypes.shears.get()))
        {
            return PREPARING;
        }

        if (worker.getMainHandItem() != null)
        {
            if (walkingToAnimal(sheep))
            {
                return getState();
            }

            int enchantmentLevel = worker.getMainHandItem().getEnchantmentLevel(Utils.getRegistryValue(Enchantments.FORTUNE, world));
            enchantmentLevel *= Math.max(1.0, (getPrimarySkillLevel() / 5.0));

            worker.swing(InteractionHand.MAIN_HAND);

            final List<ItemStack> items = new ArrayList<>();
            if (!this.world.isClientSide())
            {
                sheep.setSheared(true);
                int qty = 1 + worker.getRandom().nextInt(enchantmentLevel + 1);

                for (int j = 0; j < qty; ++j)
                {
                    items.add(new ItemStack(ITEM_BY_DYE.get(sheep.getColor())));
                }
            }

            sheep.playSound(SoundEvents.SHEEP_SHEAR, 1.0F, 1.0F);
            new LocalizedParticleEffectMessage(new ItemStack(ITEM_BY_DYE.get(sheep.getColor())), sheep.getOnPos().above()).sendToTrackingEntity(worker);
            dyeSheepChance(sheep);

            CitizenItemUtils.damageItemInHand(worker, InteractionHand.MAIN_HAND, 1);

            worker.getCitizenExperienceHandler().addExperience(XP_PER_ACTION);
            incrementActionsDoneAndDecSaturation();

            for (final ItemStack item : items)
            {
                building.getModule(STATS_MODULE).incrementBy(ITEM_OBTAINED + ";" + item.getItem().getDescriptionId(), item.getCount());
                InventoryUtils.transferItemStackIntoNextBestSlotInItemHandler(item, (worker.getInventoryCitizen()));
            }
        }

        return DECIDE;
    }

    /**
     * Possibly dyes a sheep based on their Worker Hut Level
     *
     * @param sheep the {@link Sheep} to possibly dye.
     */
    private void dyeSheepChance(final Sheep sheep)
    {
        if (building != null && building.getSetting(BuildingShepherd.DYEING).getValue())
        {
            final int chanceToDye = building.getBuildingLevel();
            final int rand = worker.getRandom().nextInt(HUNDRED_PERCENT_CHANCE);

            if (rand <= chanceToDye)
            {
                final DyeColor[] colors = DyeColor.values();
                final int dyeIndex = worker.getRandom().nextInt(colors.length);
                sheep.setColor(colors[dyeIndex]);
            }
        }
    }
}
