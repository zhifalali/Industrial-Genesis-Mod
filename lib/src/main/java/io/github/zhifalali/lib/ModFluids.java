package io.github.zhifalali.lib;

import io.github.zhifalali.lib.block.FluidCellBlock;
import io.github.zhifalali.lib.block.FluidCellBlockEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fluids.FluidType;
import net.minecraftforge.fluids.ForgeFlowingFluid;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** M4 Forge 接线：示例流体的 FluidType/Fluid、流体格方块与方块实体类型。 */
public final class ModFluids {

    public static final DeferredRegister<FluidType> FLUID_TYPES =
            DeferredRegister.create(ForgeRegistries.Keys.FLUID_TYPES, ZhifalaliLib.MOD_ID);
    public static final DeferredRegister<Fluid> FLUIDS =
            DeferredRegister.create(ForgeRegistries.FLUIDS, ZhifalaliLib.MOD_ID);
    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, ZhifalaliLib.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, ZhifalaliLib.MOD_ID);

    public static final RegistryObject<FluidType> TEST_FLUID_TYPE = FLUID_TYPES.register("test_fluid",
            () -> new TintedFluidType(FluidType.Properties.create()
                    .descriptionId("fluid.zhifalali_lib.test_fluid")
                    .density(1000)
                    .viscosity(1000)
                    .temperature(300)));

    public static final RegistryObject<ForgeFlowingFluid> TEST_FLUID = FLUIDS.register("test_fluid",
            () -> new ForgeFlowingFluid.Source(testFluidProperties()));
    public static final RegistryObject<ForgeFlowingFluid> TEST_FLUID_FLOWING = FLUIDS.register("flowing_test_fluid",
            () -> new ForgeFlowingFluid.Flowing(testFluidProperties()));

    public static final RegistryObject<FluidCellBlock> FLUID_CELL_BLOCK = BLOCKS.register("fluid_cell",
            () -> new FluidCellBlock(Block.Properties.of()
                    .strength(-1.0F, 3600000.0F)
                    .noCollission()
                    .noOcclusion()
                    .noLootTable()
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));

    public static final RegistryObject<BlockEntityType<FluidCellBlockEntity>> FLUID_CELL_BE =
            BLOCK_ENTITIES.register("fluid_cell",
                    () -> BlockEntityType.Builder.of(FluidCellBlockEntity::new, FLUID_CELL_BLOCK.get()).build(null));

    private ModFluids() {
    }

    private static ForgeFlowingFluid.Properties testFluidProperties() {
        return new ForgeFlowingFluid.Properties(TEST_FLUID_TYPE, TEST_FLUID, TEST_FLUID_FLOWING)
                .slopeFindDistance(4)
                .levelDecreasePerBlock(1)
                .tickRate(5);
    }

    public static void register(IEventBus modBus) {
        FLUID_TYPES.register(modBus);
        FLUIDS.register(modBus);
        BLOCKS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
    }
}
