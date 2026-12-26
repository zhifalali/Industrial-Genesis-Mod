package io.github.zhifalali.lib.render;

import io.github.zhifalali.lib.render.GreedyMesher.Quad;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * R31 通用网格缓存：按 key 保存不可变 List&lt;Quad&gt;，访问顺序 LRU，同时受
 * 条目数（默认 4096）与 quad 总数双上限约束。
 * <p>键可取 (variantId, volumeHash) 一类值；未命中由调用方重建后 put。</p>
 */
public final class MeshCache<K> {

    public static final int DEFAULT_CAPACITY = 4096;
    public static final int DEFAULT_MAX_QUADS = 1_000_000;

    private final int capacity;
    private final int maxQuads;
    private final LinkedHashMap<K, List<Quad>> entries;
    private int quadCount;
    private long hits;
    private long misses;
    private long evictions;

    public MeshCache() {
        this(DEFAULT_CAPACITY, DEFAULT_MAX_QUADS);
    }

    public MeshCache(int capacity, int maxQuads) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be >= 1, got " + capacity);
        }
        if (maxQuads < 1) {
            throw new IllegalArgumentException("maxQuads must be >= 1, got " + maxQuads);
        }
        this.capacity = capacity;
        this.maxQuads = maxQuads;
        this.entries = new LinkedHashMap<>(Math.min(capacity, 64) * 2, 0.75F, true);
    }

    /** 命中返回缓存的不可变列表，未命中返回 null；计入命中/未命中统计。 */
    public List<Quad> get(K key) {
        Objects.requireNonNull(key, "key");
        List<Quad> cached = entries.get(key);
        if (cached == null) {
            misses++;
            return null;
        }
        hits++;
        return cached;
    }

    /** 存入（或替换）key 的网格并做 LRU/quad 预算淘汰；超过 maxQuads 的单条网格直接拒绝。 */
    public List<Quad> put(K key, List<Quad> quads) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(quads, "quads");
        if (quads.size() > maxQuads) {
            throw new IllegalArgumentException("mesh has " + quads.size()
                    + " quads, exceeds maxQuads " + maxQuads);
        }
        List<Quad> copy = List.copyOf(quads);
        List<Quad> old = entries.remove(key);
        if (old != null) {
            quadCount -= old.size();
        }
        entries.put(key, copy);
        quadCount += copy.size();
        evictIfNeeded();
        return copy;
    }

    private void evictIfNeeded() {
        Iterator<Map.Entry<K, List<Quad>>> iterator = entries.entrySet().iterator();
        while ((entries.size() > capacity || quadCount > maxQuads) && iterator.hasNext()) {
            Map.Entry<K, List<Quad>> eldest = iterator.next();
            quadCount -= eldest.getValue().size();
            iterator.remove();
            evictions++;
        }
    }

    public int size() {
        return entries.size();
    }

    public int capacity() {
        return capacity;
    }

    public int maxQuads() {
        return maxQuads;
    }

    public int quadCount() {
        return quadCount;
    }

    public long hits() {
        return hits;
    }

    public long misses() {
        return misses;
    }

    public long evictions() {
        return evictions;
    }

    /** 清空条目与 quad 计数；累计统计保持不变。 */
    public void clear() {
        entries.clear();
        quadCount = 0;
    }
}
