package ru.merchhub.prototype;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

/** A draft for an independent product. Reservations and history belong to the old ID. */
final class ProductCopy {
    private ProductCopy() {}

    static JSONObject draft(JSONObject source, ProductTags tags) throws JSONException {
        JSONObject copy = new JSONObject()
                .put("id", UUID.randomUUID().toString())
                .put("name", source.optString("name") + " (копия)")
                .put("cost", source.optDouble("cost", 0))
                .put("price", source.optDouble("price", 0))
                .put("stock", source.optInt("stock", 0))
                .put("status", source.optString("status", "В наличии"));
        // Public name defaults to the new name at save time. Photo files are immutable.
        String photo = source.optString("photoFile", "");
        if (!photo.isEmpty()) copy.put("photoFile", photo);
        tags.assign(copy, tags.selection(source));
        return copy;
    }
}
