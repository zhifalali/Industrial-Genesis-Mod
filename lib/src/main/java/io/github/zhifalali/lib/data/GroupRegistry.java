package io.github.zhifalali.lib.data;

import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.Optional;

/** 组宏注册表：{@code data/zhifalali/groups/<id>.json} 的快照。 */
public final class GroupRegistry {

    public static final GroupRegistry EMPTY = new GroupRegistry(Map.of());

    private final Map<ResourceLocation, GroupDef> byId;

    private GroupRegistry(Map<ResourceLocation, GroupDef> byId) {
        this.byId = Map.copyOf(byId);
    }

    public static GroupRegistry of(Map<ResourceLocation, GroupDef> groups) {
        return new GroupRegistry(groups);
    }

    public Optional<GroupDef> find(ResourceLocation id) {
        return Optional.ofNullable(byId.get(id));
    }

    public int size() {
        return byId.size();
    }
}