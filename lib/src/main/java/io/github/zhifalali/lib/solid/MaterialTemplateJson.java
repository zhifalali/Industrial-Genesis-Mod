package io.github.zhifalali.lib.solid;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** 解析 {@code templates/moisture/<id>.json}；缺省字段按硬材料处理，坏值抛异常由调用方记告警跳过。 */
public final class MaterialTemplateJson {

    private MaterialTemplateJson() {
    }

    public static MaterialTemplate read(String id, JsonObject json) {
        HardnessClass hardness = HardnessClass.parse(optString(json, "hardness_class", "hard"));
        double capacity = optDouble(json, "capacity", 0.0);
        double init = optDouble(json, "init", 0.0);
        double diffuse = optDouble(json, "diffuse", 0.0);
        int diffuseInterval = optInt(json, "diffuse_interval", 10);
        boolean downward = json.has("downward") && json.get("downward").getAsBoolean();
        double evap = optDouble(json, "evap", 0.0);
        int evapInterval = optInt(json, "evap_interval", 20);
        double mergeTolerance = optDouble(json, "merge_tolerance", 0.05);
        double threshold = 0.0;
        String product = "";
        double fine = 0.0;
        if (json.has("fluidize") && json.get("fluidize").isJsonObject()) {
            JsonObject fluidize = json.getAsJsonObject("fluidize");
            threshold = optDouble(fluidize, "threshold", 0.0);
            product = optString(fluidize, "product", "");
            fine = optDouble(fluidize, "fine_fraction", 0.0);
        }
        return new MaterialTemplate(id, hardness, capacity, init, diffuse, diffuseInterval, downward,
                evap, evapInterval, mergeTolerance, threshold, product, fine);
    }

    private static String optString(JsonObject json, String key, String fallback) {
        return json.has(key) ? json.get(key).getAsString() : fallback;
    }

    private static double optDouble(JsonObject json, String key, double fallback) {
        JsonElement element = json.get(key);
        return element == null ? fallback : element.getAsDouble();
    }

    private static int optInt(JsonObject json, String key, int fallback) {
        JsonElement element = json.get(key);
        return element == null ? fallback : element.getAsInt();
    }
}
