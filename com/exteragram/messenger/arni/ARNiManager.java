package com.exteragram.messenger.arni;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.UserConfig;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ARNiManager {

    public static final String API_BASE = "https://arnigram-api.itelegramu.workers.dev";
    public static final long ADMIN_USER_ID = 7475998426L;

    private static final String PREFS_NAME = "arnigram_cosmetics";
    private static final ExecutorService executor = Executors.newCachedThreadPool();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    // Кэш экипированной кастомизации всех пользователей (userId -> JSONObject equipped)
    private static final ConcurrentHashMap<Long, JSONObject> userCosmeticsCache = new ConcurrentHashMap<>();

    public interface ApiCallback {
        void onResult(boolean ok, JSONObject data, String error);
    }

    public static boolean isAdmin(int currentAccount) {
        return UserConfig.getInstance(currentAccount).getClientUserId() == ADMIN_USER_ID;
    }

    public static SharedPreferences getPrefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static JSONObject getCachedCosmetics(long userId) {
        return userCosmeticsCache.get(userId);
    }

    public static String getEquippedValue(long userId, String type) {
        JSONObject obj = userCosmeticsCache.get(userId);
        if (obj != null && obj.has(type) && !obj.isNull(type)) {
            return obj.optString(type, null);
        }
        return null;
    }

    public static void fetchMyInventory(long userId, ApiCallback callback) {
        getRequest(API_BASE + "/api/me?user_id=" + userId, (ok, data, error) -> {
            if (ok && data != null) {
                JSONObject user = data.optJSONObject("user");
                if (user != null) {
                    JSONObject equipped = user.optJSONObject("equipped");
                    if (equipped != null) {
                        userCosmeticsCache.put(userId, equipped);
                    }
                }
            }
            if (callback != null) callback.onResult(ok, data, error);
        });
    }

    public static void redeemPromo(long userId, String code, ApiCallback callback) {
        try {
            JSONObject body = new JSONObject();
            body.put("user_id", userId);
            body.put("code", code);
            postRequest(API_BASE + "/api/redeem", body, (ok, data, error) -> {
                if (ok && data != null) {
                    JSONObject user = data.optJSONObject("user");
                    if (user != null && user.optJSONObject("equipped") != null) {
                        userCosmeticsCache.put(userId, user.optJSONObject("equipped"));
                    }
                }
                if (callback != null) callback.onResult(ok, data, error);
            });
        } catch (Exception e) {
            if (callback != null) callback.onResult(false, null, e.getMessage());
        }
    }

    public static void equipItem(long userId, String type, String value, ApiCallback callback) {
        try {
            JSONObject body = new JSONObject();
            body.put("user_id", userId);
            body.put("type", type);
            body.put("value", value == null ? JSONObject.NULL : value);
            postRequest(API_BASE + "/api/equip", body, (ok, data, error) -> {
                if (ok && data != null && data.optJSONObject("equipped") != null) {
                    userCosmeticsCache.put(userId, data.optJSONObject("equipped"));
                }
                if (callback != null) callback.onResult(ok, data, error);
            });
        } catch (Exception e) {
            if (callback != null) callback.onResult(false, null, e.getMessage());
        }
    }

    public static void createPromo(String adminKey, String code, String type, String title, String value, int maxUses, ApiCallback callback) {
        try {
            JSONObject body = new JSONObject();
            body.put("admin_key", adminKey);
            body.put("code", code);
            body.put("type", type);
            body.put("title", title);
            body.put("value", value);
            body.put("max_uses", maxUses);
            postRequest(API_BASE + "/admin/create-promo", body, callback);
        } catch (Exception e) {
            if (callback != null) callback.onResult(false, null, e.getMessage());
        }
    }

    public static void fetchUsersCosmetics(List<Long> ids, Runnable onDone) {
        if (ids == null || ids.isEmpty()) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(ids.get(i));
        }
        getRequest(API_BASE + "/api/users?ids=" + sb, (ok, data, error) -> {
            if (ok && data != null) {
                JSONObject users = data.optJSONObject("users");
                if (users != null) {
                    Iterator<String> keys = users.keys();
                    while (keys.hasNext()) {
                        String key = keys.next();
                        try {
                            long uid = Long.parseLong(key);
                            JSONObject eq = users.optJSONObject(key);
                            if (eq != null) userCosmeticsCache.put(uid, eq);
                        } catch (Exception ignored) {}
                    }
                }
            }
            if (onDone != null) onDone.run();
        });
    }

    private static void getRequest(String urlStr, ApiCallback callback) {
        executor.execute(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                handleResponse(conn, callback);
            } catch (Exception e) {
                postResult(callback, false, null, e.getMessage());
            }
        });
    }

    private static void postRequest(String urlStr, JSONObject payload, ApiCallback callback) {
        executor.execute(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
                }
                handleResponse(conn, callback);
            } catch (Exception e) {
                postResult(callback, false, null, e.getMessage());
            }
        });
    }

    private static void handleResponse(HttpURLConnection conn, ApiCallback callback) throws Exception {
        int code = conn.getResponseCode();
        InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
        BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) sb.append(line);
        reader.close();

        JSONObject json = new JSONObject(sb.toString());
        boolean ok = json.optBoolean("ok", false);
        String err = json.optString("error", "Ошибка сервера (" + code + ")");
        postResult(callback, ok, json, ok ? null : err);
    }

    private static void postResult(ApiCallback callback, boolean ok, JSONObject data, String error) {
        if (callback == null) return;
        mainHandler.post(() -> callback.onResult(ok, data, error));
    }
}
