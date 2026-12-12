package io.github.zhifalali.lib.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.zhifalali.lib.chem.Element;
import io.github.zhifalali.lib.chem.ElementTable;
import io.github.zhifalali.lib.log.Log;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * 元素表与物态表的数据驱动加载（任务书 M1 / R12）。
 *
 * <p>目录约定：{@code data/<ns>/elements/<symbol>.json}、{@code data/<ns>/substances/<id>.json}。
 * 任一文件解析失败只记告警并跳过，绝不阻断其它文件或崩溃（M1 验收）。</p>
 */
public final class DataLoader {

    private static final String ELEMENTS_DIR = "elements";
    private static final String SUBSTANCES_DIR = "substances";

    private DataLoader() {
    }

    /** 一次加载的不可变快照。 */
    public record Snapshot(ElementTable elements, SubstanceRegistry substances, List<String> warnings) {

        public static final Snapshot EMPTY = new Snapshot(ElementTable.EMPTY, SubstanceRegistry.EMPTY, List.of());

        public Snapshot {
            warnings = List.copyOf(warnings);
        }

        public boolean hasWarnings() {
            return !warnings.isEmpty();
        }
    }

    /** 从资源包读取全部元素与物质。 */
    public static Snapshot load(ResourceManager resources) {
        List<String> warnings = new ArrayList<>();
        List<Element> elements = new ArrayList<>();

        for (Map.Entry<ResourceLocation, Resource> entry : resources
                .listResources(ELEMENTS_DIR, id -> id.getPath().endsWith(".json")).entrySet()) {
            ResourceLocation id = entry.getKey();
            try (InputStream in = entry.getValue().open()) {
                elements.add(ElementJson.read(readObject(in)));
            } catch (Exception e) {
                warnings.add(ELEMENTS_DIR + "/" + id + ": " + e.getMessage());
                Log.warn("跳过元素 {}：{}", id, e.getMessage());
            }
        }

        ElementTable table = ElementTable.of(elements);
        Map<ResourceLocation, Substance> substances = new LinkedHashMap<>();

        for (Map.Entry<ResourceLocation, Resource> entry : resources
                .listResources(SUBSTANCES_DIR, id -> id.getPath().endsWith(".json")).entrySet()) {
            ResourceLocation file = entry.getKey();
            try (InputStream in = entry.getValue().open()) {
                JsonObject json = readObject(in);
                ResourceLocation id = substanceId(file, json);
                if (substances.containsKey(id)) {
                    warnings.add("duplicate substance id " + id + " (from " + file + ")，后者覆盖前者");
                }
                Substance substance = SubstanceJson.read(id, json);
                List<String> unknown = substance.unknownElements(table);
                if (!unknown.isEmpty()) {
                    warnings.add("substance " + id + " 引用了元素表缺失的元素 " + unknown);
                }
                substances.put(id, substance);
            } catch (Exception e) {
                warnings.add(SUBSTANCES_DIR + "/" + file + ": " + e.getMessage());
                Log.warn("跳过物质 {}：{}", file, e.getMessage());
            }
        }

        for (String warning : warnings) {
            Log.warn(warning);
        }
        Log.stage("M1", "加载完成: 元素 {} 个, 物质 {} 个, 告警 {} 条",
                table.size(), substances.size(), warnings.size());
        return new Snapshot(table, SubstanceRegistry.of(substances), warnings);
    }

    /** 供单元测试：只解析一份元素 JSON。 */
    public static Element parseElement(JsonObject json) {
        return ElementJson.read(json);
    }

    /** 供单元测试：只解析一份物质 JSON。 */
    public static Substance parseSubstance(ResourceLocation id, JsonObject json) {
        return SubstanceJson.read(id, json);
    }

    private static JsonObject readObject(InputStream in) {
        JsonElement element = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException("root must be a JSON object");
        }
        return element.getAsJsonObject();
    }

    @Nullable
    private static ResourceLocation substanceId(ResourceLocation file, JsonObject json) {
        JsonElement explicit = json.get("id");
        if (explicit == null || explicit.isJsonNull()) {
            String path = file.getPath();
            int slash = path.lastIndexOf('/');
            String name = slash >= 0 ? path.substring(slash + 1) : path;
            if (name.endsWith(".json")) {
                name = name.substring(0, name.length() - 5);
            }
            return new ResourceLocation(file.getNamespace(), name);
        }
        return ResourceLocation.tryParse(explicit.getAsString());
    }

    /**
     * 服务端重载监听：{@code AddReloadListenerEvent} 里注册。
     *
     * <p>1.20.1：{@code reload(PreparationBarrier, ResourceManager, ProfilerFiller, ProfilerFiller, Executor, Executor)}。</p>
     */
    public static final class ReloadListener extends PreparableReloadListener {

        private volatile Snapshot snapshot = Snapshot.EMPTY;

        public Snapshot snapshot() {
            return snapshot;
        }

        @Override
        public CompletableFuture<Void> reload(PreparationBarrier barrier, ResourceManager resources,
                                              ProfilerFiller preparationProfiler, ProfilerFiller reloadProfiler,
                                              Executor backgroundExecutor, Executor gameExecutor) {
            return CompletableFuture
                    .supplyAsync(() -> load(resources), backgroundExecutor)
                    .thenCompose(barrier::wait)
                    .thenAccept(loaded -> {
                        this.snapshot = loaded;
                        Log.stage("M1", "数据重载完成：{} 物质", loaded.substances().size());
                    });
        }
    }
}