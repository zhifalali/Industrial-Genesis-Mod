package io.github.zhifalali.lib.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.Map;

/**
 * {@code substances/<id>.json} 的解析（任务书附录 C.2）。
 *
 * <p>解析器只做结构与数值校验；语义错误（缺元素等）由加载器汇总成告警，不阻断加载。</p>
 */
public final class SubstanceJson {

    private SubstanceJson() {
    }

    public static Substance read(ResourceLocation id, JsonObject json) {
        String formula = optString(json, "formula");
        Substance.Structure structure = readStructure(json);
        Map<Phase, PhaseData> phases = readPhases(json);
        Substance.Saturation saturation = readSaturation(json);
        int[] glow = readGlow(json);
        int color = readColor(json);
        String gtMaterial = optString(json, "gt_material");
        return new Substance(id, formula, structure, phases, saturation, glow, color, gtMaterial);
    }

    private static Map<Phase, PhaseData> readPhases(JsonObject json) {
        JsonObject phasesJson = json.getAsJsonObject("phases");
        if (phasesJson == null) {
            throw new IllegalArgumentException("missing \"phases\"");
        }
        Map<Phase, PhaseData> phases = new EnumMap<>(Phase.class);
        for (Phase phase : Phase.values()) {
            JsonObject phaseJson = phasesJson.getAsJsonObject(phase.jsonKey());
            if (phaseJson == null) {
                continue;
            }
            phases.put(phase, readPhase(phase, phaseJson));
        }
        if (phases.isEmpty()) {
            throw new IllegalArgumentException("no known phase in \"phases\"");
        }
        return phases;
    }

    private static PhaseData readPhase(Phase phase, JsonObject json) {
        double density = optDouble(json, "density", 0.0);
        double cp = optDouble(json, "cp", Double.NaN);
        Double meltingT = null;
        Double meltingLatent = null;
        JsonObject melting = json.getAsJsonObject("melting");
        if (melting != null) {
            meltingT = requireDouble(melting, "t");
            meltingLatent = optDouble(melting, "latent", 0.0);
        }
        Double boilingT = null;
        Double boilingLatent = null;
        JsonObject boiling = json.getAsJsonObject("boiling");
        if (boiling != null) {
            boilingT = requireDouble(boiling, "t");
            boilingLatent = optDouble(boiling, "latent", 0.0);
        }
        String densityModel = optString(json, "density_model");
        if (!(cp > 0.0)) {
            throw new IllegalArgumentException("phase " + phase.jsonKey() + ": cp must be > 0");
        }
        return new PhaseData(density, cp, meltingT, meltingLatent, boilingT, boilingLatent, densityModel);
    }

    @Nullable
    private static Substance.Structure readStructure(JsonObject json) {
        JsonObject structure = json.getAsJsonObject("structure");
        if (structure == null) {
            return null;
        }
        String type = optString(structure, "type");
        String value = optString(structure, "value");
        if (type == null || value == null) {
            throw new IllegalArgumentException("structure requires type and value");
        }
        return new Substance.Structure(type, value);
    }

    @Nullable
    private static Substance.Saturation readSaturation(JsonObject json) {
        JsonObject saturation = json.getAsJsonObject("saturation");
        if (saturation == null) {
            return null;
        }
        String type = optString(saturation, "type");
        if (!"antoine".equals(type)) {
            throw new IllegalArgumentException("unsupported saturation type: " + type);
        }
        double a = requireDouble(saturation, "A");
        double b = requireDouble(saturation, "B");
        double c = requireDouble(saturation, "C");
        double rangeMin = 0.0;
        double rangeMax = 0.0;
        JsonArray range = saturation.getAsJsonArray("range");
        if (range != null && range.size() == 2) {
            rangeMin = range.get(0).getAsDouble();
            rangeMax = range.get(1).getAsDouble();
        }
        return Substance.Saturation.antoine(a, b, c, rangeMin, rangeMax);
    }

    private static int[] readGlow(JsonObject json) {
        JsonArray array = json.getAsJsonArray("glow");
        if (array == null || array.size() != 3) {
            return new int[]{800, 1500, 2000};
        }
        return new int[]{array.get(0).getAsInt(), array.get(1).getAsInt(), array.get(2).getAsInt()};
    }

    private static int readColor(JsonObject json) {
        String raw = optString(json, "color");
        if (raw == null) {
            return 0xFFFFFF;
        }
        String hex = raw.startsWith("0x") || raw.startsWith("0X") ? raw.substring(2) : raw;
        try {
            return (int) Long.parseLong(hex, 16);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("invalid color: " + raw);
        }
    }

    @Nullable
    private static String optString(JsonObject json, String key) {
        JsonElement element = json.get(key);
        return element == null || element.isJsonNull() ? null : element.getAsString();
    }

    private static double requireDouble(JsonObject json, String key) {
        JsonElement element = json.get(key);
        if (element == null || element.isJsonNull()) {
            throw new IllegalArgumentException("missing numeric field: " + key);
        }
        return element.getAsDouble();
    }

    private static double optDouble(JsonObject json, String key, double fallback) {
        JsonElement element = json.get(key);
        return element == null || element.isJsonNull() ? fallback : element.getAsDouble();
    }
}