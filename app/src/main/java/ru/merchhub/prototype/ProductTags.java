package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Products refer to stable IDs so renaming a tag never changes its assignments. */
final class ProductTags {
    private final Map<String, String> labels = new LinkedHashMap<>();

    private ProductTags() {}

    ProductTags copy() {
        ProductTags draft = new ProductTags();
        draft.labels.putAll(labels);
        return draft;
    }

    static ProductTags load(JSONObject data) throws JSONException {
        ProductTags tags = new ProductTags();
        JSONArray definitions = data.optJSONArray("tags");
        if (definitions != null) {
            for (int i = 0; i < definitions.length(); i++) {
                JSONObject entry = definitions.optJSONObject(i);
                if (entry == null) continue;
                String id = entry.optString("id", "");
                String name = clean(entry.optString("name", ""));
                if (!id.isEmpty() && !name.isEmpty()) tags.labels.put(id, name);
            }
        }
        // Only migrate types actually used by old cards. Explicitly empty selections stay empty.
        JSONArray products = data.optJSONArray("products");
        if (products != null) {
            for (int i = 0; i < products.length(); i++) {
                JSONObject product = products.optJSONObject(i);
                if (product == null || !product.has("type")) continue;
                String type = clean(product.optString("type", ""));
                if (!product.has("tagIds") && !type.isEmpty()) {
                    String id = tags.find(type);
                    if (id == null) id = tags.create(type);
                    tags.assign(product, Collections.singleton(id));
                }
                product.remove("type");
            }
        }
        tags.store(data);
        return tags;
    }

    void store(JSONObject data) throws JSONException {
        JSONArray definitions = new JSONArray();
        for (String id : labels.keySet()) {
            definitions.put(new JSONObject().put("id", id).put("name", labels.get(id)));
        }
        data.put("tags", definitions);
    }

    Set<String> ids() {
        return Collections.unmodifiableSet(labels.keySet());
    }

    String name(String id) {
        return labels.get(id);
    }

    private static String clean(String name) {
        return name.replaceAll("[\\s\\p{Z}]+", " ").trim();
    }

    private String find(String name) {
        for (Map.Entry<String, String> entry : labels.entrySet()) {
            if (entry.getValue().equalsIgnoreCase(name)) return entry.getKey();
        }
        return null;
    }

    private String validated(String input, String currentId) {
        String name = clean(input);
        if (name.isEmpty()) throw new IllegalArgumentException("Введите название тега");
        String duplicate = find(name);
        if (duplicate != null && !duplicate.equals(currentId)) {
            throw new IllegalArgumentException("Такой тег уже есть");
        }
        return name;
    }

    String create(String name) {
        String id = UUID.randomUUID().toString();
        labels.put(id, validated(name, null));
        return id;
    }

    void rename(String id, String name) {
        if (!labels.containsKey(id)) throw new IllegalArgumentException("Тег не найден");
        labels.put(id, validated(name, id));
    }

    Set<String> selection(JSONObject product) {
        Set<String> result = new LinkedHashSet<>();
        JSONArray refs = product.optJSONArray("tagIds");
        if (refs != null) {
            for (int i = 0; i < refs.length(); i++) {
                String id = refs.optString(i);
                if (labels.containsKey(id)) result.add(id);
            }
        }
        return result;
    }

    void assign(JSONObject product, Set<String> chosen) throws JSONException {
        JSONArray refs = new JSONArray();
        for (String id : chosen) {
            if (labels.containsKey(id)) refs.put(id);
        }
        product.put("tagIds", refs);
        product.remove("type");
    }

    void delete(String id, JSONArray products) throws JSONException {
        for (int i = 0; i < products.length(); i++) {
            JSONObject product = products.optJSONObject(i);
            if (product == null) continue;
            Set<String> refs = selection(product);
            if (refs.remove(id)) assign(product, refs);
        }
        labels.remove(id);
    }

    boolean matches(JSONObject product, String query, Set<String> required) {
        return matches(product, query, required, true);
    }

    boolean matches(JSONObject product, String query, Set<String> required, boolean requireAll) {
        Set<String> assigned = selection(product);
        if (!required.isEmpty() && (requireAll
                ? !assigned.containsAll(required) : Collections.disjoint(assigned, required))) return false;
        String needle = query.trim().toLowerCase(Locale.ROOT);
        if (needle.isEmpty() || product.optString("name").toLowerCase(Locale.ROOT).contains(needle)
                || product.optString("shelfName").toLowerCase(Locale.ROOT).contains(needle)) return true;
        for (String id : assigned) {
            if (name(id).toLowerCase(Locale.ROOT).contains(needle)) return true;
        }
        return false;
    }
}
