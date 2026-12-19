package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.core.UnitScale;
import io.github.zhifalali.lib.sim.FluidCell;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FluidAppearanceTest {

    private static double luma(int argb) {
        return 0.299 * ((argb >> 16) & 0xFF) + 0.587 * ((argb >> 8) & 0xFF) + 0.114 * (argb & 0xFF);
    }

    private static double saturation(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        return max == 0 ? 0 : (double) (max - min) / max;
    }

    private static int maxChannelDiff(int a, int b) {
        int d = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            d = Math.max(d, Math.abs(((a >> shift) & 0xFF) - ((b >> shift) & 0xFF)));
        }
        return d;
    }

    @Test
    void baseColorsAndConcentration() {
        assertEquals(0xFF2F5FD0, FluidAppearance.baseColor("water"));
        assertEquals(FluidAppearance.baseColor("unknown_solvent"), FluidAppearance.baseColor("other_unknown"));
        assertEquals(0.0, FluidAppearance.concentration(FluidCell.pure(1000)));
        assertEquals(0.1, FluidAppearance.concentration(
                FluidCell.of(1000, Map.of("salt", 100L))), 1e-12);
        assertEquals(0.0, FluidAppearance.concentration(FluidCell.empty()));
    }

    @Test
    void concentrationBrightensAndDesaturates() {
        int base = FluidAppearance.baseColor("water");
        int c05 = FluidAppearance.tint(base, 0.05, 300.0);
        int c10 = FluidAppearance.tint(base, 0.10, 300.0);
        assertTrue(maxChannelDiff(c05, c10) >= 4,
                "c=0.05 与 0.10 应有肉眼可辨色差，最大通道差 " + maxChannelDiff(c05, c10));
        assertTrue(luma(c10) > luma(c05) && luma(c05) > luma(base), "浓度升高应提亮");
        assertTrue(saturation(c10) < saturation(c05) && saturation(c05) < saturation(base), "浓度升高应降饱和");
        assertEquals(base, FluidAppearance.tint(base, 0.0, 300.0));
        assertEquals(0xFF, FluidAppearance.tint(base, 0.05, 300.0) >>> 24);
    }

    @Test
    void temperatureTintAndGlowColors() {
        int base = FluidAppearance.baseColor("water");
        int cool = FluidAppearance.tint(base, 0.0, 300.0);
        int hot = FluidAppearance.tint(base, 0.0, 2000.0);
        assertTrue(luma(hot) > luma(cool), "高温应更亮");
        assertEquals(0.0, FluidAppearance.hotWeight(800.0));
        assertEquals(FluidAppearance.MAX_GLOW_WEIGHT, FluidAppearance.hotWeight(2000.0));
        assertEquals(0xFF8B1A0A, FluidAppearance.glowColor(800.0));
        assertEquals(0xFFFFD8A8, FluidAppearance.glowColor(1500.0));
        assertEquals(0xFFFFFF66, FluidAppearance.glowColor(2000.0));
        assertEquals(0xFF8B1A0A, FluidAppearance.glowColor(300.0));
        assertEquals(0xFFFFFF66, FluidAppearance.glowColor(2500.0));
    }

    @Test
    void lightLevelThresholdsAndMonotonic() {
        assertEquals(0, FluidAppearance.lightLevel(300.0));
        assertEquals(0, FluidAppearance.lightLevel(799.999));
        assertEquals(4, FluidAppearance.lightLevel(800.0));
        assertEquals(9, FluidAppearance.lightLevel(1500.0));
        assertEquals(15, FluidAppearance.lightLevel(2000.0));
        assertEquals(15, FluidAppearance.lightLevel(3000.0));
        int previous = 0;
        for (double t = 300.0; t <= 2200.0; t += 25.0) {
            int level = FluidAppearance.lightLevel(t);
            assertTrue(level >= previous, "lightLevel 应随温度单调不减 @ " + t);
            assertTrue(level >= 0 && level <= 15);
            previous = level;
        }
    }

    @Test
    void voxelSpecFollowsUnitScale() {
        // B=20,S=1（默认）：20×20×20，20 级
        assertEquals(20, IGVoxel.topSizePx(UnitScale.DEFAULT));
        assertEquals(20, IGVoxel.sideWidthPx(UnitScale.DEFAULT));
        assertEquals(20, IGVoxel.sideHeightPx(UnitScale.DEFAULT));
        // B=10,S=1：10×10×10，10 级
        UnitScale ten = UnitScale.ofBase(10, 1);
        assertEquals(10, IGVoxel.topSizePx(ten));
        assertEquals(10, IGVoxel.sideWidthPx(ten));
        assertEquals(10, IGVoxel.sideHeightPx(ten));
        // B=10,S=2 与 B=20,S=1 同为边长 20
        assertEquals(20, IGVoxel.topSizePx(UnitScale.ofBase(10, 2)));
        assertEquals(20, IGVoxel.sideHeightPx(UnitScale.ofBase(10, 2)));
        // S=2：40×40×40
        UnitScale two = UnitScale.of(2);
        assertEquals(40, IGVoxel.topSizePx(two));
        assertEquals(40, IGVoxel.sideWidthPx(two));
        assertEquals(40, IGVoxel.sideHeightPx(two));
        // 旧口径 B=60,S=1 仍是 60×60×60
        UnitScale legacy = UnitScale.ofBase(60, 1);
        assertEquals(60, IGVoxel.topSizePx(legacy));
        assertEquals(60, IGVoxel.sideHeightPx(legacy));
        assertEquals(2, IGVoxel.bandCount(UnitScale.DEFAULT)); // 20 级 → 2 档
        assertEquals(1, IGVoxel.bandCount(ten));
        assertEquals(4, IGVoxel.bandCount(two));
        assertEquals(6, IGVoxel.bandCount(legacy));
        assertEquals(10, IGVoxel.LEVELS_PER_BAND);
        assertEquals(0, IGVoxel.bandForHeight(0));
        assertEquals(0, IGVoxel.bandForHeight(9));
        assertEquals(1, IGVoxel.bandForHeight(10));
        assertEquals(1, IGVoxel.bandForHeight(19));
        assertEquals(5, IGVoxel.bandForHeight(59));
        assertEquals(1.03, IGVoxel.brightness(0), 1e-12);
        assertEquals(0.97, IGVoxel.brightness(1), 1e-12);
        assertEquals(1.03, IGVoxel.brightness(2), 1e-12);
        for (UnitScale scale : new UnitScale[]{ten, UnitScale.ofBase(10, 2), UnitScale.DEFAULT, two, legacy}) {
            // §17：边长 L=B·S，截面与高度同长（不是旧的 30×30×60 截面）
            assertEquals(IGVoxel.sideHeightPx(scale), IGVoxel.topSizePx(scale), scale.toString());
            assertEquals(IGVoxel.sideWidthPx(scale), IGVoxel.topSizePx(scale), scale.toString());
            assertEquals(scale.sideLength(), IGVoxel.topSizePx(scale), scale.toString());
            assertEquals((scale.levels() + 9) / 10, IGVoxel.bandCount(scale), scale.toString());
        }
        // 贴图基础资产遵守 R5 / §1：单文件 ≤32×32
        assertEquals(30, IGVoxel.TOP_TEXTURE_PX);
        assertEquals(30, IGVoxel.SIDE_TEXTURE_PX);
        assertTrue(IGVoxel.BASE_TEXTURE_PX <= 32);
    }

    @Test
    void bandBrightnessIsDiscreteAndClamped() {
        int argb = 0xFF806040;
        assertEquals(IGVoxel.shade(argb, 1.03), IGVoxel.bandColor(argb, 0));
        assertEquals(IGVoxel.shade(argb, 0.97), IGVoxel.bandColor(argb, 1));
        int brighter = IGVoxel.bandColor(argb, 0);
        int darker = IGVoxel.bandColor(argb, 1);
        assertTrue(luma(brighter) > luma(darker));
        assertEquals(0xFFFFFFFF, IGVoxel.shade(0xFFFFFFFF, 1.03));
        assertEquals(0xFF000000, IGVoxel.shade(0xFF000000, 1.03));
        assertEquals(0x80FFFFFF, IGVoxel.shade(0x80FFFFFF, 1.03));
    }
}
