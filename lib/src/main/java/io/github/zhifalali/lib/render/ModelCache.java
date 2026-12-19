package io.github.zhifalali.lib.render;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * (variantId, V hash) → 网格 的 LRU 缓存（§15.3）。
 * 非线程安全，由客户端渲染线程独占使用。
 */
public final class ModelCache<K, V> {

    private final int capacity;
    private final LinkedHashMap<K, V> entries;

    public ModelCache(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be >= 1, got " + capacity);
        }
        this.capacity = capacity;
        this.entries = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > ModelCache.this.capacity;
            }
        };
    }

    public V get(K key) {
        return entries.get(Objects.requireNonNull(key, "key"));
    }

    public void put(K key, V value) {
        entries.put(Objects.requireNonNull(key, "key"), Objects.requireNonNull(value, "value"));
    }

    public boolean contains(K key) {
        return entries.containsKey(Objects.requireNonNull(key, "key"));
    }

    public int size() {
        return entries.size();
    }

    public int capacity() {
        return capacity;
    }

    public void clear() {
        entries.clear();
    }
}
