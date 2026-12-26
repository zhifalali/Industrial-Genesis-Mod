package io.github.zhifalali.lib.render;

/**
 * R31 顶点写入目标的最小接口。{@link VertexWriter} 只通过它写顶点，不依赖任何客户端类，
 * 因而可以在单元测试里用记录型 sink 验证位置/UV/颜色/光照/法线。
 * <p>每个格调用一次 {@link #setCellOrigin(float, float, float, float)} 设置格原点与像素尺寸，
 * 之后该格所有顶点都以局部像素坐标写入；热路径不创建临时对象。</p>
 */
public interface VertexSink {

    /**
     * 设置当前格的世界原点（相机相对，单位：方块）与 1 px 对应的方块尺寸。
     * 整格只调用一次；顶点写入时位置 = 原点 + 像素坐标 * pixelSize。
     */
    void setCellOrigin(float x, float y, float z, float pixelSize);

    /** 写入一个顶点：局部像素坐标、ARGB 顶点色、UV、打包光照/覆盖层与法线。 */
    void vertex(float xPx, float yPx, float zPx, int argb, float u, float v,
                int packedLight, int packedOverlay, float nx, float ny, float nz);
}
