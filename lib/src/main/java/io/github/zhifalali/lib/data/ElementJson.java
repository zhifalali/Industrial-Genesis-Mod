package io.github.zhifalali.lib.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.zhifalali.lib.chem.Element;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code elements/<symbol>.json} 的解析（任务书附录 C.1，v1.29）。
 * {@code atomic_mass} 必填；{@code isotopes} 可选（缺省 = 只按原子量算 M）。
 */
public final class ElementJson {

    private ElementJson() {
    }

    public static Element read(JsonObject json) {
        int atomicNumber = requireInt(json, "atomic_number");
        String symbol = requireString(json, "symbol");
        double atomicMass = requireDouble(json, "atomic_mass");
        if (!(atomicMass > 0.0)) {
            throw new IllegalArgumentException("element " + symbol + " atomic_mass must be > 0");
        }
        List<Element.Isotope> isotopes = new ArrayList<>();
        JsonArray isotopesJson = json.getAsJsonArray("isotopes");
        if (isotopesJson != null && !isotopesJson.isEmpty()) {
            double abundanceSum = 0.0;
            for (JsonElement element : isotopesJson) {
                JsonObject isotope = element.getAsJsonObject();
                int massNumber = requireInt(isotope, "mass_number");
                double abundance = requireDouble(isotope, "abundance");
                double mass = requireDouble(isotope, "mass");
                if (abundance < 0.0 || abundance > 1.0) {
                    throw new IllegalArgumentException("isotope abundance out of [0,1]: " + symbol + "-" + massNumber);
                }
                abundanceSum += abundance;
                boolean radioactive = isotope.has("radioactive") && isotope.get("radioactive").getAsBoolean();
                Double halfLife = isotope.has("half_life_y") ? isotope.get("half_life_y").getAsDouble() : null;
                String decayTo = isotope.has("decay_to") ? isotope.get("decay_to").getAsString() : null;
                isotopes.add(new Element.Isotope(massNumber, abundance, mass, radioactive, halfLife, decayTo));
            }
            if (abundanceSum > 0.0 && Math.abs(abundanceSum - 1.0) > 0.01) {
                throw new IllegalArgumentException("isotope abundances for " + symbol + " sum to " + abundanceSum);
            }
        }
        return new Element(atomicNumber, symbol, atomicMass, isotopes);
    }

    private static int requireInt(JsonObject json, String key) {
        JsonElement element = json.get(key);
        if (element == null || element.isJsonNull()) {
            throw new IllegalArgumentException("missing integer field: " + key);
        }
        return element.getAsInt();
    }

    private static double requireDouble(JsonObject json, String key) {
        JsonElement element = json.get(key);
        if (element == null || element.isJsonNull()) {
            throw new IllegalArgumentException("missing numeric field: " + key);
        }
        return element.getAsDouble();
    }

    private static String requireString(JsonObject json, String key) {
        JsonElement element = json.get(key);
        if (element == null || element.isJsonNull()) {
            throw new IllegalArgumentException("missing string field: " + key);
        }
        return element.getAsString();
    }
}
