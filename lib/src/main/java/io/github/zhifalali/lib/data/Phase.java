package io.github.zhifalali.lib.data;

/** 三相（任务书 §2「三相 phase」）。 */
public enum Phase {
    SOLID("solid"),
    LIQUID("liquid"),
    GAS("gas");

    private final String jsonKey;

    Phase(String jsonKey) {
        this.jsonKey = jsonKey;
    }

    public String jsonKey() {
        return jsonKey;
    }

    public static Phase fromJsonKey(String key) {
        for (Phase phase : values()) {
            if (phase.jsonKey.equals(key)) {
                return phase;
            }
        }
        throw new IllegalArgumentException("unknown phase: " + key);
    }
}