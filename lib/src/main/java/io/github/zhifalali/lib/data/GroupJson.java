package io.github.zhifalali.lib.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.zhifalali.lib.chem.AtomGraph;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** {@code groups/<id>.json} 解析（任务书 R12.2 / R13.1）。 */
public final class GroupJson {

    private GroupJson() {
    }

    public static GroupDef read(ResourceLocation id, JsonObject json) {
        String kind = json.has("kind") ? json.get("kind").getAsString() : "functional";
        List<AtomGraph.Atom> atoms = new ArrayList<>();
        JsonArray atomsJson = json.getAsJsonArray("atoms");
        if (atomsJson == null || atomsJson.isEmpty()) {
            throw new IllegalArgumentException("group " + id + " has no atoms");
        }
        for (JsonElement element : atomsJson) {
            JsonObject atom = element.getAsJsonObject();
            atoms.add(new AtomGraph.Atom(requireString(atom, "k"), requireString(atom, "el"),
                    atom.has("isotope") && !atom.get("isotope").isJsonNull() ? atom.get("isotope").getAsInt() : null));
        }
        List<GroupDef.Bond> bonds = new ArrayList<>();
        JsonArray bondsJson = json.getAsJsonArray("bonds");
        if (bondsJson != null) {
            for (JsonElement element : bondsJson) {
                JsonObject bond = element.getAsJsonObject();
                bonds.add(new GroupDef.Bond(requireString(bond, "a"), requireString(bond, "b"),
                        bond.get("order").getAsInt(),
                        bond.has("energy") ? bond.get("energy").getAsDouble() : null));
            }
        }
        List<GroupDef.Port> ports = new ArrayList<>();
        JsonArray portsJson = json.getAsJsonArray("ports");
        if (portsJson != null) {
            for (JsonElement element : portsJson) {
                JsonObject port = element.getAsJsonObject();
                ports.add(new GroupDef.Port(requireString(port, "atom"), port.get("order").getAsInt()));
            }
        }
        return new GroupDef(kind, atoms, bonds, ports);
    }

    private static String requireString(JsonObject json, String key) {
        JsonElement element = json.get(key);
        if (element == null || element.isJsonNull()) {
            throw new IllegalArgumentException("missing string field: " + key);
        }
        return element.getAsString();
    }
}