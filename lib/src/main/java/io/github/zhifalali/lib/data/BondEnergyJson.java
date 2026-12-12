package io.github.zhifalali.lib.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.zhifalali.lib.chem.BondEnergyTable;

import java.util.ArrayList;
import java.util.List;

/** {@code bond_energy.json}：{@code {"bonds":[{"a":"C","b":"H","order":1,"energy":413}]}}。 */
public final class BondEnergyJson {

    private BondEnergyJson() {
    }

    public static List<BondEnergyTable.Entry> read(JsonObject json) {
        JsonArray bonds = json.getAsJsonArray("bonds");
        List<BondEnergyTable.Entry> entries = new ArrayList<>();
        if (bonds == null) {
            return entries;
        }
        for (JsonElement element : bonds) {
            JsonObject bond = element.getAsJsonObject();
            entries.add(new BondEnergyTable.Entry(bond.get("a").getAsString(), bond.get("b").getAsString(),
                    bond.get("order").getAsInt(), bond.get("energy").getAsDouble()));
        }
        return entries;
    }
}