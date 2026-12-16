package io.github.zhifalali.lib.sim;

/** 体素格坐标（世界格内局部坐标；渲染缩放不改变此逻辑坐标）。 */
public record CellPos(int x, int y, int z) {

    public CellPos neighbor(Direction direction) {
        return new CellPos(x + direction.dx(), y + direction.dy(), z + direction.dz());
    }
}
