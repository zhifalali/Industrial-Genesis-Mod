package io.github.zhifalali.lib.data;

import net.minecraft.resources.ResourceLocation;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 物质注册表快照：同一 id 后加载者覆盖先加载者，并记录一条告警（任务书 M1）。 */
public final class SubstanceRegistry {

    public static final SubstanceRegistry EMPTY = new SubstanceRegistry(Map.of());

    private final Map<ResourceLocation, Substance> byId;

    private SubstanceRegistry(Map<ResourceLocation, Substance> byId) {
        this.byId = Collections.unmodifiableMap(new LinkedHashMap<>(byId));
    }

    public static SubstanceRegistry of(Map<ResourceLocation, Substance> substances) {
        return new SubstanceRegistry(substances);
    }

    public Optional<Substance> find(ResourceLocation id) {
        return Optional.ofNullable(byId.get(id));
    }

    public Substance require(ResourceLocation id) {
        Substance substance = byId.get(id);
        if (substance == null) {
            throw new IllegalArgumentException("unknown substance: " + id);
        }
        return substance;
    }

    public boolean contains(ResourceLocation id) {
        return byId.containsKey(id);
    }

    public Collection<Substance> all() {
        return byId.values();
    }

    public int size() {
        return byId.size();
    }

    public List<Substance> namespace(String namespace) {
        return byId.values().stream()
                .filter(s -> s.id().getNamespace().equals(namespace))
                .toList();
    }
}