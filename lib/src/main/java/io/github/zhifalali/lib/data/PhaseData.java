package io.github.zhifalali.lib.data;

/**
 * 单一相的热物性（任务书附录 C.2 的 {@code phases.{solid|liquid|gas}}）。
 *
 * @param density            密度 kg/m³；气相的密度由 {@link #densityModel()} 决定，此值可为 0
 * @param heatCapacity       比热 J/(g·K)
 * @param meltingTemperature 熔点 K（仅固相有；由加载器从数据文件的 °C 转换，见 {@link io.github.zhifalali.lib.core.Units#celsiusToKelvin}）
 * @param meltingLatent      熔化潜热 J/g（仅固相有）
 * @param boilingTemperature 沸点 K（仅液相有；同样由 °C 转换）
 * @param boilingLatent      汽化潜热 J/g（仅液相有）
 * @param densityModel       气相密度模型，如 {@code ideal_gas}；其余相为 null
 */
public record PhaseData(
        double density,
        double heatCapacity,
        Double meltingTemperature,
        Double meltingLatent,
        Double boilingTemperature,
        Double boilingLatent,
        String densityModel) {

    public PhaseData {
        if (density < 0.0 || Double.isNaN(density)) {
            throw new IllegalArgumentException("density must be >= 0");
        }
        if (!(heatCapacity > 0.0)) {
            throw new IllegalArgumentException("heat capacity must be > 0");
        }
    }

    public boolean isFrozen() {
        return meltingTemperature != null;
    }

    public boolean isBoiling() {
        return boilingTemperature != null;
    }
}