package io.github.zhifalali.lib.render;

/**
 * R31 批量提交目标：一次 {@link #acquire()} 对应一次缓冲获取，一次 {@link #release()}
 * 对应一次同 RenderType 的提交。客户端实现负责绑定 {@code VertexConsumer} 与姿态矩阵；
 * 测试实现可计数并记录写入的顶点。
 */
public interface FluidSubmitTarget {

    /** 为一份 RenderType 缓冲取得可写 sink；同一帧所有条目共用这一个 sink。 */
    VertexSink acquire();

    /** 提交并释放本帧缓冲。 */
    void release();
}
