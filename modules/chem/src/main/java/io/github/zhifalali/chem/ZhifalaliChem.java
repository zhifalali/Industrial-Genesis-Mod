package io.github.zhifalali.chem;

import net.minecraftforge.fml.common.Mod;

/**
 * zhifalali's Chemistry 入口类。
 *
 * <p>本模块只依赖 zhifalali_lib，不依赖其他内容模块（任务书 §1）。
 * 结构占位阶段：只注册 mod 元数据，具体内容在对应里程碑实现。</p>
 */
@Mod(zhifalali_chem.class)
public final class ZhifalaliChem {

    public static final String MOD_ID = "zhifalali_chem";

    public ZhifalaliChem() {
        // 里程碑实现入口；当前为空壳，保证零硬依赖下可启动。
    }
}