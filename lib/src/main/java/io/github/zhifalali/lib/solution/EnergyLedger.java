package io.github.zhifalali.lib.solution;

/**
 * R4.2 能量账本：E_src → E_vap → E_work + E_heat（+ 冷凝时 E_latent 回流）。
 *
 * <p>账本不变量：{@code E_src = E_work + E_heat + E_latentStored + E_rejected}。
 * {@link #storeLatent(double)} 把已气化的潜热记入 {@code E_latentStored}；
 * {@link #divideLatentToWork()} 按 {@code workFraction}（默认 0.35）把正在膨胀做功的
 * 那部分潜热分给 {@code E_work}，剩余仍以潜热形式存在蒸汽里；冷凝时
 * {@link #releaseLatent(double)} 把它全部回写为 {@code E_heat}，并记入
 * {@code E_latentReturned}（它是 heat 的子集，不重复计入不变量）。</p>
 *
 * <p>每 {@link #AUDIT_INTERVAL_TICKS} tick 对活跃格调用 {@link #audit(double)}：
 * {@code |ΣE - E0| / E0 >= 5%} 时置降级标志，关闭 R11 地形/方块破坏、只保留蒸汽云。</p>
 */
public final class EnergyLedger {

    public static final double DEFAULT_WORK_FRACTION = 0.35D;
    public static final double DEFAULT_TOLERANCE = 0.05D;
    public static final int AUDIT_INTERVAL_TICKS = 10;

    private final double workFraction;
    private double sourceJ;
    private double workJ;
    private double heatJ;
    private double latentStoredJ;
    private double latentReturnedJ;
    private double rejectedJ;
    private boolean degraded;

    public EnergyLedger() {
        this(DEFAULT_WORK_FRACTION);
    }

    public EnergyLedger(double workFraction) {
        if (!Double.isFinite(workFraction) || workFraction < 0.0D || workFraction > 1.0D) {
            throw new IllegalArgumentException("workFraction must be in [0,1], got " + workFraction);
        }
        this.workFraction = workFraction;
    }

    public double workFraction() {
        return workFraction;
    }

    private static double requireNonNegativeFinite(String name, double value) {
        if (!Double.isFinite(value) || value < 0.0D) {
            throw new IllegalArgumentException(name + " must be finite and >= 0, got " + value);
        }
        return value;
    }

    /** 记入外部热源/燃料/熔融显热输入 E_src。 */
    public void recordSource(double j) {
        sourceJ += requireNonNegativeFinite("j", j);
    }

    /** 气化消耗的能量转为蒸汽中的潜热 E_vap / E_latentStored（不改变 E_src 总量）。 */
    public void storeLatent(double j) {
        latentStoredJ += requireNonNegativeFinite("j", j);
    }

    /**
     * 膨胀做功：从当前储存的潜热中按 workFraction 分出 E_work，剩余潜热继续留在蒸汽里。
     * 返回本次做功能量 J。
     */
    public double divideLatentToWork() {
        double work = latentStoredJ * workFraction;
        workJ += work;
        latentStoredJ -= work;
        return work;
    }

    /** 冷凝回流：从蒸汽潜热中释放最多 j 到 E_heat，返回实际释放量。 */
    public double releaseLatent(double j) {
        requireNonNegativeFinite("j", j);
        double released = Math.min(j, latentStoredJ);
        latentStoredJ -= released;
        heatJ += released;
        latentReturnedJ += released;
        return released;
    }

    /** 显热/余热回写格 T（直接来自 E_src 的分配，或外部热源）。 */
    public void recordHeat(double j) {
        heatJ += requireNonNegativeFinite("j", j);
    }

    /** 损耗/被拒绝的能量；计入守恒账的出口。 */
    public void recordRejected(double j) {
        rejectedJ += requireNonNegativeFinite("j", j);
    }

    public double sourceJ() {
        return sourceJ;
    }

    public double workJ() {
        return workJ;
    }

    public double heatJ() {
        return heatJ;
    }

    public double latentStoredJ() {
        return latentStoredJ;
    }

    /** 冷凝时回流到 heat 的潜热累计（heatJ 的子集，不重复计入总量）。 */
    public double latentReturnedJ() {
        return latentReturnedJ;
    }

    public double rejectedJ() {
        return rejectedJ;
    }

    public double accountedJ() {
        return workJ + heatJ + latentStoredJ + rejectedJ;
    }

    /** 守恒误差 |ΣE - E0| / E0；E0=0 时返回 0。 */
    public double balanceError() {
        if (Math.abs(sourceJ) < 1.0E-12D) {
            return 0.0D;
        }
        return Math.abs(accountedJ() - sourceJ) / Math.abs(sourceJ);
    }

    public boolean isBalanced(double tolerance) {
        if (!Double.isFinite(tolerance) || tolerance < 0.0D) {
            throw new IllegalArgumentException("tolerance must be finite and >= 0, got " + tolerance);
        }
        return balanceError() <= tolerance;
    }

    /** 账本对账：不满足容差则置降级标志并返回 true。 */
    public boolean audit(double tolerance) {
        if (!isBalanced(tolerance)) {
            degraded = true;
        }
        return degraded;
    }

    public boolean audit() {
        return audit(DEFAULT_TOLERANCE);
    }

    public boolean degraded() {
        return degraded;
    }

    /** 降级后关闭 R11 的地形/方块破坏。 */
    public boolean terrainDamageAllowed() {
        return !degraded;
    }

    /** 降级时仍保留蒸汽云。 */
    public boolean steamCloudAllowed() {
        return true;
    }
}