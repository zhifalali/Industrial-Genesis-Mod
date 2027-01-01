package io.github.zhifalali.lib.solid;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** 材料模板表：内置默认值可被数据包 {@code templates/moisture/<id>.json} 覆盖（同名替换）。 */
public final class MaterialTable {

    private static final MaterialTable DEFAULTS = new MaterialTable(defaultTemplates());

    private final Map<String, MaterialTemplate> templates;

    private MaterialTable(Map<String, MaterialTemplate> templates) {
        this.templates = Collections.unmodifiableMap(new LinkedHashMap<>(templates));
    }

    public static MaterialTable of(List<MaterialTemplate> list) {
        Map<String, MaterialTemplate> map = new LinkedHashMap<>();
        for (MaterialTemplate template : list) {
            map.put(template.id(), template);
        }
        return new MaterialTable(map);
    }

    public static MaterialTable defaults() {
        return DEFAULTS;
    }

    /** 用覆盖表替换默认表里的同 id 模板，并补充新 id。 */
    public static MaterialTable withOverrides(Map<String, MaterialTemplate> overrides) {
        if (overrides == null || overrides.isEmpty()) {
            return DEFAULTS;
        }
        Map<String, MaterialTemplate> merged = new LinkedHashMap<>(defaultTemplates());
        for (Map.Entry<String, MaterialTemplate> entry : overrides.entrySet()) {
            MaterialTemplate template = Objects.requireNonNull(entry.getValue(), "template " + entry.getKey());
            merged.put(entry.getKey(), template);
        }
        return new MaterialTable(merged);
    }

    public Optional<MaterialTemplate> find(String id) {
        return Optional.ofNullable(templates.get(id));
    }

    /** 未收录的物质按硬材料处理（不吸湿、不流化、不可铲）。 */
    public MaterialTemplate template(String id) {
        return templates.getOrDefault(Objects.requireNonNull(id, "id"), MaterialTemplate.hard(id));
    }

    public HardnessClass hardnessClass(String id) {
        return template(id).hardnessClass();
    }

    public Set<String> ids() {
        return templates.keySet();
    }

    private static Map<String, MaterialTemplate> defaultTemplates() {
        Map<String, MaterialTemplate> map = new LinkedHashMap<>();
        for (MaterialTemplate template : List.of(
                soft("dirt", 0.30, 0.02, 0.02, 10, true, 0.005, 20, 0.05, 0.25, "mud", 0.70),
                soft("clay", 0.40, 0.04, 0.015, 10, true, 0.004, 20, 0.04, 0.30, "clay_slurry", 0.85),
                soft("sand", 0.25, 0.0, 0.03, 10, true, 0.010, 10, 0.03, 0.22, "sand_slurry", 0.95),
                soft("gravel", 0.05, 0.0, 0.015, 10, true, 0.010, 10, 0.02, 0.0, "", 0.0),
                soft("snow", 0.45, 0.01, 0.02, 10, false, 0.020, 10, 0.05, 0.40, "snow_slurry", 1.0),
                soft("wood_chips", 0.40, 0.02, 0.01, 10, false, 0.005, 20, 0.05, 0.35, "wood_slurry", 0.50),
                soft("wood", 0.40, 0.02, 0.01, 10, false, 0.005, 20, 0.05, 0.35, "wood_slurry", 0.50),
                MaterialTemplate.hard("stone"),
                MaterialTemplate.hard("iron"),
                MaterialTemplate.hard("copper"),
                MaterialTemplate.hard("glass"),
                MaterialTemplate.hard("ceramic"))) {
            map.put(template.id(), template);
        }
        return map;
    }

    private static MaterialTemplate soft(String id, double capacity, double init, double diffuse,
                                         int diffuseInterval, boolean downward, double evap, int evapInterval,
                                         double mergeTolerance, double threshold, String product, double fine) {
        return new MaterialTemplate(id, HardnessClass.SOFT, capacity, init, diffuse, diffuseInterval, downward,
                evap, evapInterval, mergeTolerance, threshold, product, fine);
    }
}
