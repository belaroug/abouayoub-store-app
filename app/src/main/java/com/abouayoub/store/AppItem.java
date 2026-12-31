package com.abouayoub.store;

import org.json.JSONObject;

public class AppItem {
    public final String id;
    public final String name;
    public final String packageName;
    public final String versionName;
    public final int versionCode;
    public final String size;
    public final String category;
    public final String description;
    public final String iconUrl;
    public final String apkUrl;
    public int downloadCount;

    public AppItem(
            String id,
            String name,
            String packageName,
            String versionName,
            int versionCode,
            String size,
            String category,
            String description,
            String iconUrl,
            String apkUrl
    ) {
        this(id, name, packageName, versionName, versionCode, size, category, description, iconUrl, apkUrl, -1);
    }

    public AppItem(
            String id,
            String name,
            String packageName,
            String versionName,
            int versionCode,
            String size,
            String category,
            String description,
            String iconUrl,
            String apkUrl,
            int downloadCount
    ) {
        this.id = id;
        this.name = name;
        this.packageName = packageName;
        this.versionName = versionName;
        this.versionCode = versionCode;
        this.size = size;
        this.category = category;
        this.description = description;
        this.iconUrl = iconUrl;
        this.apkUrl = apkUrl;
        this.downloadCount = downloadCount;
    }

    public static AppItem fromJson(JSONObject obj) {
        return new AppItem(
                obj.optString("id", ""),
                obj.optString("name", ""),
                obj.optString("packageName", ""),
                obj.optString("versionName", "1.0"),
                obj.optInt("versionCode", 1),
                obj.optString("size", ""),
                obj.optString("category", ""),
                obj.optString("description", ""),
                obj.optString("iconUrl", ""),
                obj.optString("apkUrl", ""),
                obj.has("downloadCount") ? obj.optInt("downloadCount", -1) : -1
        );
    }
}
