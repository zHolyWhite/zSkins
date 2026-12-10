package org.zhw.offlineskins;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/** Uploads skins to MineSkin (API v2, queue endpoints) and returns textures signed by Mojang. */
final class MineSkinClient {

    record Textures(String value, String signature) {}

    /** skinUrl: the image as hosted on textures.minecraft.net. variant: classic, slim or unknown. */
    record Generated(Textures textures, String skinUrl, String variant) {}

    private static final String QUEUE = "https://api.mineskin.org/v2/queue";
    private static final Duration JOB_TIMEOUT = Duration.ofSeconds(90);

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    // One request at a time: respects MineSkin's limit even when many players change skins together.
    private final ReentrantLock lock = new ReentrantLock(true);
    private final String userAgent;
    private final Supplier<String> apiKey;
    private long nextAllowedAt;

    MineSkinClient(String userAgent, Supplier<String> apiKey) {
        this.userAgent = userAgent;
        this.apiKey = apiKey;
    }

    /**
     * url: an https link to the image (MineSkin downloads it) or "data:image/png;base64,...".
     * variant null lets MineSkin decide. Blocking: never call it from the main thread.
     */
    Generated generate(String url, String variant) throws IOException, InterruptedException {
        lock.lock();
        try {
            long wait = nextAllowedAt - System.currentTimeMillis();
            if (wait > 0) Thread.sleep(wait);

            JsonObject body = new JsonObject();
            body.addProperty("url", url);
            body.addProperty("visibility", "unlisted");
            if (variant != null) body.addProperty("variant", variant);
            JsonObject res = send(request(QUEUE)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString())), true);

            long deadline = System.nanoTime() + JOB_TIMEOUT.toNanos();
            while (!res.has("skin") || res.get("skin").isJsonNull()) {
                JsonObject job = res.getAsJsonObject("job");
                String status = job == null ? "unknown" : job.get("status").getAsString();
                if (status.equals("failed") || status.equals("completed")) throw new SkinException("error.mineskin", "error", errorOf(res));
                if (System.nanoTime() > deadline) throw new SkinException("error.mineskin-timeout");
                Thread.sleep(1000);
                res = send(request(QUEUE + "/" + URLEncoder.encode(job.get("id").getAsString(), StandardCharsets.UTF_8)).GET(), false);
            }

            JsonObject skin = res.getAsJsonObject("skin");
            JsonObject texture = skin.getAsJsonObject("texture");
            JsonObject data = texture.getAsJsonObject("data");
            return new Generated(
                    new Textures(data.get("value").getAsString(), data.get("signature").getAsString()),
                    texture.getAsJsonObject("url").get("skin").getAsString(),
                    skin.has("variant") ? skin.get("variant").getAsString() : "unknown");
        } finally {
            lock.unlock();
        }
    }

    private HttpRequest.Builder request(String uri) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(uri))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", userAgent);
        String key = apiKey.get();
        if (key != null && !key.isBlank()) b.header("Authorization", "Bearer " + key.trim());
        return b;
    }

    private JsonObject send(HttpRequest.Builder b, boolean generation) throws IOException, InterruptedException {
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        JsonObject json;
        try {
            json = JsonParser.parseString(r.body()).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new SkinException("error.service-http", "service", "MineSkin", "code", r.statusCode());
        }
        if (generation && json.has("rateLimit")) {
            JsonObject next = json.getAsJsonObject("rateLimit").getAsJsonObject("next");
            if (next != null) nextAllowedAt = System.currentTimeMillis() + next.get("relative").getAsLong();
        }
        if (r.statusCode() == 429) throw new SkinException("error.service-busy", "service", "MineSkin");
        if (r.statusCode() >= 400) throw new SkinException("error.mineskin", "error", errorOf(json));
        return json;
    }

    private static String errorOf(JsonObject json) {
        JsonArray errors = json.getAsJsonArray("errors");
        if (errors != null && !errors.isEmpty()) {
            JsonObject e = errors.get(0).getAsJsonObject();
            if (e.has("message")) return e.get("message").getAsString();
        }
        return "unknown error";
    }
}
