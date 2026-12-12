package io.github.zhifalali.lib.data;

import io.github.zhifalali.lib.chem.AtomGraph;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 组宏定义（任务书 R13.1）：一组原子 + 组内键 + 若干必须被宿主消耗的 port。
 *
 * <p>刻意不含 {@code ResourceLocation}，以便脱离 Minecraft 做纯逻辑单测；
 * 注册表用 id 索引它。</p>
 */
public record GroupDef(String kind, List<AtomGraph.Atom> atoms, List<Bond> bonds, List<Port> ports) {

    public GroupDef {
        atoms = atoms == null ? List.of() : List.copyOf(atoms);
        bonds = bonds == null ? List.of() : List.copyOf(bonds);
        ports = ports == null ? List.of() : List.copyOf(ports);
        if (atoms.isEmpty()) {
            throw new IllegalArgumentException("group has no atoms");
        }
    }

    public record Bond(String a, String b, int order, @Nullable Double energy) {
    }

    /** 空余价键：{@code atom} 是组内原子键，{@code order} 是宿主键必须等于的键级。 */
    public record Port(String atom, int order) {
    }
}