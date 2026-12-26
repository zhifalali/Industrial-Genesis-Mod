package io.github.zhifalali.lib.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.zhifalali.lib.render.VertexSink;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * R31 的真实客户端 {@link VertexSink}：整帧取一次 PoseStack.Pose 矩阵，每格只更新
 * 相机相对的格原点；顶点直接写入同一个 {@link VertexConsumer}，不经过中间缓冲、
 * 不装箱、不创建 {@code BlockPos}。
 */
public final class PoseVertexSink implements VertexSink {

    private VertexConsumer consumer;
    private Matrix4f pose;
    private Matrix3f normalMatrix;
    private float originX;
    private float originY;
    private float originZ;
    private float pixelSize;

    public PoseVertexSink() {
    }

    /** 绑定本帧的顶点消费者与姿态矩阵（整帧只取一次矩阵引用）。 */
    public void begin(VertexConsumer consumer, PoseStack.Pose pose) {
        this.consumer = consumer;
        this.pose = pose.pose();
        this.normalMatrix = pose.normal();
    }

    @Override
    public void setCellOrigin(float x, float y, float z, float pixelSize) {
        this.originX = x;
        this.originY = y;
        this.originZ = z;
        this.pixelSize = pixelSize;
    }

    @Override
    public void vertex(float xPx, float yPx, float zPx, int argb, float u, float v,
                       int packedLight, int packedOverlay, float nx, float ny, float nz) {
        float x = originX + xPx * pixelSize;
        float y = originY + yPx * pixelSize;
        float z = originZ + zPx * pixelSize;
        consumer.vertex(pose, x, y, z)
                .color((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, (argb >>> 24) & 0xFF)
                .uv(u, v)
                .overlayCoords(packedOverlay)
                .uv2(packedLight)
                .normal(normalMatrix, nx, ny, nz)
                .endVertex();
    }
}
