package io.github.zhifalali.lib.data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.zhifalali.lib.chem.BondEnergyTable;
import io.github.zhifalali.lib.chem.Element;
import io.github.zhifalali.lib.chem.ElementTable;
import io.github.zhifalali.lib.log.Log;
import io.github.zhifalali.lib.solid.MaterialTemplate;
import io.github.zhifalali.lib.solid.MaterialTemplateJson;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;

import javax.annotation.Nullable;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * 数据包加载：elements → bond_energy → groups → substances，顺序不可换。
 *
 * <p>任何一条坏数据只记错误并跳过，不把整包打崩（R12.2）。</p>
 */
public final class DataLoader implements PreparableReloadListener {

    public static final ResourceLocation ROOT = ResourceLocation.fromNamespaceAndPath("zhifalali", "data");
    private static final String NS = "zhifalali";
    private static final String PREFIX = "data/";
    private static final DataLoader INSTANCE = new DataLoader();

    private volatile Snapshot snapshot = Snapshot.empty();

    public static DataLoader get() {
        return INSTANCE;
    }

    @Nullable
    public GroupRegistry groups() {
        return snapshot.groups;
    }

    public ElementTable elements() {
        return snapshot.elements;
    }

    public BondEnergyTable bondEnergies() {
        return snapshot.bondEnergies;
    }

    public SubstanceRegistry substances() {
        return snapshot.registry;
    }

    public List<String> errors() {
        return snapshot.errors;
    }

    /** §20 材料/含水量模板（{@code data/zhifalali/templates/moisture/<id>.json}，同名覆盖内置默认）。 */
    public Map<String, MaterialTemplate> materialTemplates() {
        return snapshot.materialTemplates;
    }

    /** 当前快照（未加载完成时是空快照）。 */
    public Snapshot snapshot() {
        return snapshot;
    }

    @Override
    public CompletableFuture<Void> reload(PreparationBarrier barrier, ResourceManager manager,
                                          ProfilerFiller prepareProfiler, ProfilerFiller reloadProfiler,
                                          Executor backgroundExecutor, Executor gameExecutor) {
        return CompletableFuture.supplyAsync(() -> load(manager), backgroundExecutor)
                .thenCompose(barrier::wait)
                .thenAcceptAsync(snap -> {
                    this.snapshot = snap;
                    for (String error : snap.errors) {
                        Log.warn("数据错误: " + error);
                    }
                    Log.info("数据载入完成: 元素 " + snap.elements.size() + ", 物质 " + snap.registry.size()
                            + ", 警告 " + snap.errors.size());
                }, gameExecutor);
    }

    private static Snapshot load(ResourceManager manager) {
        Map<ResourceLocation, Resource> resources = manager.listResources(PREFIX + NS,
                path -> path.getPath().endsWith(".json"));
        List<ResourceLocation> elementIds = new ArrayList<>();
        List<ResourceLocation> substanceIds = new ArrayList<>();
        List<ResourceLocation> groupIds = new ArrayList<>();
        List<ResourceLocation> templateIds = new ArrayList<>();
        ResourceLocation bondEnergyId = null;
        Map<ResourceLocation, Resource> byId = new LinkedHashMap<>();
        for (Map.Entry<ResourceLocation, Resource> entry : resources.entrySet()) {
            ResourceLocation fileId = entry.getKey();
            String path = fileId.getPath();
            if (!fileId.getNamespace().equals(NS) || !path.startsWith(PREFIX + NS + "/")) {
                continue;
            }
            String rel = path.substring((PREFIX + NS + "/").length());
            if (rel.endsWith(".json")) {
                rel = rel.substring(0, rel.length() - ".json".length());
            }
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(NS, PREFIX + NS + "/" + rel);
            byId.put(id, entry.getValue());
            if (rel.startsWith("elements/")) {
                elementIds.add(id);
            } else if (rel.startsWith("substances/")) {
                substanceIds.add(id);
            } else if (rel.startsWith("groups/")) {
                groupIds.add(id);
            } else if (rel.startsWith("templates/moisture/")) {
                templateIds.add(id);
            } else if (rel.equals("bond_energy")) {
                bondEnergyId = id;
            }
        }

        List<String> errors = new ArrayList<>();
        List<Element> elementsList = new ArrayList<>();
        for (ResourceLocation id : elementIds) {
            JsonObject json = read(byId.get(id), id, errors);
            if (json == null) {
                continue;
            }
            try {
                elementsList.add(ElementJson.read(json));
            } catch (RuntimeException e) {
                errors.add("元素 " + id + ": " + e.getMessage());
            }
        }
        ElementTable elements = ElementTable.of(elementsList);

        BondEnergyTable bondEnergies = BondEnergyTable.EMPTY;
        if (bondEnergyId != null) {
            JsonObject json = read(byId.get(bondEnergyId), bondEnergyId, errors);
            if (json != null) {
                try {
                    bondEnergies = BondEnergyTable.of(BondEnergyJson.read(json));
                } catch (RuntimeException e) {
                    errors.add("bond_energy: " + e.getMessage());
                }
            }
        } else {
            errors.add("缺少 data/zhifalali/bond_energy.json，键能将缺省为 0");
        }

        Map<ResourceLocation, GroupDef> groupDefs = new LinkedHashMap<>();
        for (ResourceLocation id : groupIds) {
            JsonObject json = read(byId.get(id), id, errors);
            if (json == null) {
                continue;
            }
            try {
                groupDefs.put(id, GroupJson.read(id, json));
            } catch (RuntimeException e) {
                errors.add("组 " + id + ": " + e.getMessage());
            }
        }
        GroupRegistry groups = GroupRegistry.of(groupDefs);

        Map<ResourceLocation, Substance> substances = new LinkedHashMap<>();
        for (ResourceLocation id : substanceIds) {
            JsonObject json = read(byId.get(id), id, errors);
            if (json == null) {
                continue;
            }
            try {
                substances.put(id, SubstanceJson.read(id, json, elements, groups, bondEnergies, errors));
            } catch (RuntimeException e) {
                errors.add("物质 " + id + ": " + e.getMessage());
            }
        }
        Map<String, MaterialTemplate> templates = new LinkedHashMap<>();
        for (ResourceLocation id : templateIds) {
            JsonObject json = read(byId.get(id), id, errors);
            if (json == null) {
                continue;
            }
            String templateId = id.getPath();
            int slash = templateId.lastIndexOf('/');
            if (slash >= 0) {
                templateId = templateId.substring(slash + 1);
            }
            try {
                templates.put(templateId, MaterialTemplateJson.read(templateId, json));
            } catch (RuntimeException e) {
                errors.add("材料模板 " + id + ": " + e.getMessage());
            }
        }
        return new Snapshot(elements, bondEnergies, groups, SubstanceRegistry.of(substances), errors, templates);
    }

    @Nullable
    private static JsonObject read(@Nullable Resource resource, ResourceLocation id, List<String> errors) {
        if (resource == null) {
            return null;
        }
        try (Reader reader = new InputStreamReader(resource.open(), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (Exception e) {
            errors.add("读取 " + id + " 失败: " + e.getMessage());
            return null;
        }
    }

    public record Snapshot(ElementTable elements, BondEnergyTable bondEnergies, GroupRegistry groups,
                           SubstanceRegistry registry, List<String> errors,
                           Map<String, MaterialTemplate> materialTemplates) {

        public Snapshot {
            materialTemplates = materialTemplates == null ? Map.of() : Map.copyOf(materialTemplates);
        }

        public static Snapshot empty() {
            return new Snapshot(ElementTable.EMPTY, BondEnergyTable.EMPTY, GroupRegistry.EMPTY,
                    SubstanceRegistry.EMPTY, new ArrayList<>(), Map.of());
        }
    }
}
