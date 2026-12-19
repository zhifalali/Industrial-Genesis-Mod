package io.github.zhifalali.lib.render;

/** 只读体素材质源：返回材质 id（>=0），空体素返回 -1。 */
public interface VoxelVolume {

    int sizeX();

    int sizeY();

    int sizeZ();

    int materialAt(int x, int y, int z);
}
