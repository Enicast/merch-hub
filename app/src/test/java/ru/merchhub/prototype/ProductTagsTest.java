package ru.merchhub.prototype;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.Assert.*;

public class ProductTagsTest {
    private static Set<String> ids(String... values) {
        return new LinkedHashSet<>(Arrays.asList(values));
    }

    @Test public void newCatalogAndProductsHaveNoDefaultTags() throws Exception {
        JSONObject data = new JSONObject();
        ProductTags tags = ProductTags.load(data);
        assertTrue(tags.ids().isEmpty());
        JSONObject p = new JSONObject().put("name", "Футболка");
        tags.assign(p, Collections.emptySet());
        assertTrue(tags.selection(p).isEmpty());
        assertTrue(tags.matches(p, "футболка", ids()));
    }

    @Test public void migrateUsedTypesOnceAndNeverRestoreRemovedTags() throws Exception {
        JSONObject first = new JSONObject().put("type", "Значок").put("stock", 17);
        JSONObject second = new JSONObject().put("type", " значок ");
        JSONObject third = new JSONObject().put("type", "Стикер").put("tagIds", new JSONArray());
        JSONArray products = new JSONArray().put(first).put(second).put(third);
        JSONObject data = new JSONObject().put("products", products);
        ProductTags tags = ProductTags.load(data);
        assertEquals(1, tags.ids().size());
        String id = tags.ids().iterator().next();
        assertEquals("Значок", tags.name(id));
        assertEquals(ids(id), tags.selection(first));
        assertEquals(ids(id), tags.selection(second));
        assertTrue(tags.selection(third).isEmpty());
        assertFalse(first.has("type"));
        assertEquals(ids(id), ProductTags.load(data).ids());
        tags.delete(id, products);
        tags.store(data);
        assertTrue(ProductTags.load(data).ids().isEmpty());
        assertEquals(17, first.getInt("stock"));
        assertEquals(3, products.length());
    }

    @Test public void multiTagSelectionAndUnusedNamesSurviveReload() throws Exception {
        JSONObject data = new JSONObject();
        ProductTags tags = ProductTags.load(data);
        String a = tags.create("Значок"), b = tags.create("Коты"), c = tags.create("В планах");
        JSONObject p = new JSONObject();
        tags.assign(p, ids(b, a));
        data.put("products", new JSONArray().put(p));
        tags.store(data);
        JSONObject restored = new JSONObject(data.toString());
        ProductTags after = ProductTags.load(restored);
        assertEquals(ids(a, b, c), after.ids());
        assertEquals(ids(a, b), after.selection(restored.getJSONArray("products").getJSONObject(0)));
        assertEquals("В планах", after.name(c));
    }

    @Test public void filterRequiresAllTagsAndSearchAlsoUsesNames() throws JSONException {
        ProductTags tags = ProductTags.load(new JSONObject());
        JSONObject p = new JSONObject().put("name", "К-12").put("shelfName", "Серый кот");
        String a = tags.create("Мини"), b = tags.create("Футболка"), c = tags.create("Значок");
        tags.assign(p, ids(a, b));
        assertTrue(tags.matches(p, "к-12", ids(a)));
        assertTrue(tags.matches(p, "Серый", ids(b, a)));
        assertTrue(tags.matches(p, " ФУТБ ", ids(a)));
        assertFalse(tags.matches(p, "Кот", ids(a, c)));
        assertFalse(tags.matches(p, "Значок", ids()));
        tags.assign(p, ids());
        assertFalse(tags.matches(p, "", ids(a)));
        assertTrue(tags.matches(p, "", ids()));
    }

    @Test public void renameAndDeleteAffectAllCardsButKeepOtherTags() throws Exception {
        ProductTags tags = ProductTags.load(new JSONObject());
        String a = tags.create("Сезон"), b = tags.create("Море");
        JSONObject p = new JSONObject(), q = new JSONObject();
        tags.assign(p, ids(a, b));
        tags.assign(q, ids(a));
        tags.rename(a, "Лето");
        assertTrue(tags.matches(p, "лето", ids(a)));
        assertTrue(tags.matches(q, "Лето", ids(a)));
        assertFalse(tags.matches(q, "Сезон", ids()));
        tags.delete(a, new JSONArray().put(p).put(q));
        assertEquals(ids(b), tags.selection(p));
        assertEquals(1, p.getJSONArray("tagIds").length());
        assertEquals(0, q.getJSONArray("tagIds").length());
        assertNotEquals(a, tags.create("Лето"));
        assertTrue(tags.selection(q).isEmpty());
    }

    @Test public void validateNamesAndKeepExistingLabelsOnConflict() throws Exception {
        ProductTags tags = ProductTags.load(new JSONObject());
        String id = tags.create("   Новый    год   ");
        String other = tags.create("2027");
        assertEquals("Новый год", tags.name(id));
        assertThrows(IllegalArgumentException.class, () -> tags.create("  \t\u00a0"));
        assertThrows(IllegalArgumentException.class, () -> tags.create("новый ГОД "));
        assertThrows(IllegalArgumentException.class, () -> tags.rename(other, "НОВЫЙ  год"));
        assertEquals("2027", tags.name(other));
        tags.rename(id, "Новый Год");
        assertEquals("Новый Год", tags.name(id));
    }

    @Test public void cancelledEditLeavesSelectionAndDefinitionsUntouched() throws Exception {
        ProductTags tags = ProductTags.load(new JSONObject());
        String id = tags.create("Избранное");
        JSONObject product = new JSONObject();
        tags.assign(product, ids(id));
        ProductTags draft = tags.copy();
        Set<String> selection = draft.selection(product);
        selection.clear();
        selection.add(draft.create("Черновик"));
        assertEquals(ids(id), tags.ids());
        assertEquals(ids(id), tags.selection(product));
    }
}
