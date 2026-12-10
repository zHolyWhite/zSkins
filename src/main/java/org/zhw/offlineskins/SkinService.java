package org.zhw.offlineskins;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.entity.Player;
import org.zhw.offlineskins.MineSkinClient.Generated;
import org.zhw.offlineskins.MineSkinClient.Textures;
import org.zhw.offlineskins.SkinHistory.Entry;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Storage layout (inside storage-folder):
 * <ul>
 *   <li>skins/&lt;name&gt;.png: the skin a player wears. Only the image changes, never the file name.</li>
 *   <li>cache/&lt;sha256&gt;.json: the Mojang signature of that image, so it is only signed once.</li>
 *   <li>library/&lt;sha256&gt;.png: every image ever worn, used by the history menu.</li>
 *   <li>players/&lt;name&gt;.json: each player's history (see {@link SkinHistory}).</li>
 * </ul>
 */
final class SkinService {

    static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{3,16}");
    static final Pattern UUID = Pattern.compile("[0-9a-fA-F]{8}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{12}");
    static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");
    static final int MAX_PNG_BYTES = 256 * 1024;

    private static final Pattern NAMEMC_PROFILE = Pattern.compile("/profile/([^/.?#]+)");
    private static final Pattern NAMEMC_SKIN = Pattern.compile("/skin/([A-Za-z0-9]+)");
    private static final Pattern SKINDEX_SKIN = Pattern.compile("/skin/(\\d+)");
    private static final List<String> VARIANTS = List.of("slim", "classic");

    /** What the player typed: a premium account (name or UUID) or a link to an image, plus optional arms. */
    record Source(String premium, String imageUrl, String variant) {}

    /** What /offlineskins info shows. Any field may be null. */
    record Info(boolean hasFile, String variant, Entry last) {}

    final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final OfflineSkins plugin;
    private final MineSkinClient mineSkin;
    private final SkinHistory history;

    SkinService(OfflineSkins plugin, MineSkinClient mineSkin, SkinHistory history) {
        this.plugin = plugin;
        this.mineSkin = mineSkin;
        this.history = history;
    }

    Path root() {
        String folder = plugin.getConfig().getString("storage-folder", "");
        return folder.isBlank() ? plugin.getDataFolder().toPath() : Path.of(folder);
    }

    Path skinFile(String name) {
        return root().resolve("skins").resolve(name + ".png");
    }

    boolean hasSkin(String name) {
        return NAME.matcher(name).matches() && Files.isRegularFile(skinFile(name));
    }

    /**
     * Textures of the player's PNG, or null when there is none.
     * With generate=false only the cache is read (fast, for logins) and a missing signature returns null.
     * Blocking: never call it from the main thread.
     */
    Textures load(String name, boolean generate) throws IOException, InterruptedException {
        if (!hasSkin(name)) return null;
        byte[] png = readPng(skinFile(name));
        String hash = hash(png);
        Textures cached = cached(hash);
        if (cached != null || !generate) return cached;

        String dataUrl = "data:image/png;base64," + Base64.getEncoder().encodeToString(png);
        Textures textures = mineSkin.generate(dataUrl, validate(png)).textures();
        remember(name, png, textures, "file");
        return textures;
    }

    /** /skin update: like load, but a missing PNG is an error for the player. */
    Textures reload(String name) throws IOException, InterruptedException {
        Textures textures = load(name, true);
        if (textures == null) throw new SkinException("skin.none", "player", name);
        return textures;
    }

    /**
     * /skin &lt;input&gt;: saves the skin as skins/&lt;name&gt;.png and returns its textures.
     * Blocking: never call it from the main thread.
     */
    Textures set(String name, String input) throws IOException, InterruptedException {
        if (!NAME.matcher(name).matches()) throw new SkinException("error.invalid-name");
        Source source = parse(input);
        if (source.premium() != null) {
            String other = source.premium();
            // On an offline server "/skin Pepito" first means Pepito's skin on this server.
            if (!other.equalsIgnoreCase(name) && hasSkin(other)) return copy(name, other);
            return fromPremium(name, other);
        }

        Generated generated;
        try {
            generated = mineSkin.generate(source.imageUrl(), source.variant());
        } catch (SkinException e) {
            if (!e.key.equals("error.mineskin")) throw e;
            throw new SkinException("error.link-failed", e.placeholders);
        }
        // A forced variant was signed as asked; otherwise check MineSkin's guess against the image.
        String expected = source.variant() != null ? null : generated.variant();
        return store(name, generated.skinUrl(), generated.textures(), expected, "link:" + source.imageUrl());
    }

    /** Wears a skin from the player's history again. No MineSkin request is needed. */
    Textures useFromHistory(String name, String hash) throws IOException {
        if (!NAME.matcher(name).matches()) throw new SkinException("error.invalid-name");
        if (!HASH.matcher(hash).matches()) throw new SkinException("error.history-missing");
        Path library = root().resolve("library").resolve(hash + ".png");
        Textures textures = cached(hash);
        if (textures == null || !Files.isRegularFile(library)) throw new SkinException("error.history-missing");
        byte[] png = readPng(library);
        writeAtomic(skinFile(name), png);
        history.record(name, hash, null);
        return textures;
    }

    /** Deletes skins/&lt;name&gt;.png. The image stays in the history. */
    void clear(String name) throws IOException {
        if (!NAME.matcher(name).matches()) throw new SkinException("error.invalid-name");
        Files.deleteIfExists(skinFile(name));
    }

    Info info(String name) throws IOException {
        if (!hasSkin(name)) return new Info(false, null, history.get(name).stream().findFirst().orElse(null));
        String hash = hash(readPng(skinFile(name)));
        Textures textures = cached(hash);
        Entry last = history.get(name).stream().filter(e -> e.hash().equals(hash)).findFirst().orElse(null);
        return new Info(true, textures == null ? null : variantOf(textures), last);
    }

    /** Hash of the skin the player wears now, or null. Used by the menu to mark it. */
    String currentHash(String name) throws IOException {
        return hasSkin(name) ? hash(readPng(skinFile(name))) : null;
    }

    Textures cached(String hash) throws IOException {
        Path cache = root().resolve("cache").resolve(hash + ".json");
        if (!Files.isRegularFile(cache)) return null;
        JsonObject json = JsonParser.parseString(Files.readString(cache)).getAsJsonObject();
        return new Textures(json.get("value").getAsString(), json.get("signature").getAsString());
    }

    /** textures == null removes the skin and the player goes back to Steve/Alex. */
    void apply(Player player, Textures textures) {
        player.getScheduler().run(plugin, task -> {
            PlayerProfile profile = player.getPlayerProfile();
            if (textures == null) {
                profile.removeProperty("textures");
            } else {
                profile.setProperty(new ProfileProperty("textures", textures.value(), textures.signature()));
            }
            player.setPlayerProfile(profile); // Paper re-sends the player to everyone, themselves included
        }, null);
    }

    /** Understands premium names, UUIDs, NameMC profiles and skins, Skindex skins and direct links. */
    static Source parse(String input) throws IOException {
        String[] words = input.trim().split("\\s+");
        String variant = null;
        if (words.length > 1 && VARIANTS.contains(words[words.length - 1].toLowerCase(Locale.ROOT))) {
            variant = words[words.length - 1].toLowerCase(Locale.ROOT);
            words = Arrays.copyOf(words, words.length - 1);
        }
        String text = String.join(" ", words);

        if (NAME.matcher(text).matches()) return new Source(text, null, null);
        if (UUID.matcher(text).matches()) return new Source(text.replace("-", ""), null, null);

        URI uri;
        try {
            uri = new URI(text.contains("://") ? text : "https://" + text);
        } catch (URISyntaxException e) {
            throw new SkinException("error.invalid-input");
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        if (uri.getHost() == null || !uri.getHost().contains(".") || !(scheme.equals("https") || scheme.equals("http"))) {
            throw new SkinException("error.invalid-input");
        }
        String host = "." + uri.getHost().toLowerCase(Locale.ROOT); // ".es.namemc.com": language subdomains too
        String path = uri.getPath() == null ? "" : uri.getPath();

        if (host.endsWith(".namemc.com")) {
            Matcher m = NAMEMC_PROFILE.matcher(path);
            if (m.find()) return parse(m.group(1)); // namemc.com/profile/Notch.1 → Notch
            m = NAMEMC_SKIN.matcher(path);
            if (m.find()) return new Source(null, "https://s.namemc.com/i/" + m.group(1) + ".png", variant);
            throw new SkinException("error.namemc-link");
        }
        if (host.endsWith(".minecraftskins.com")) {
            Matcher m = SKINDEX_SKIN.matcher(path);
            if (m.find()) return new Source(null, "https://www.minecraftskins.com/skin/download/" + m.group(1), variant);
            throw new SkinException("error.skindex-link");
        }
        return new Source(null, uri.toString(), variant);
    }

    /** "slim" or "classic", read from the signed textures themselves. */
    static String variantOf(Textures textures) {
        try {
            JsonObject decoded = JsonParser.parseString(new String(Base64.getDecoder().decode(textures.value()), StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject skin = decoded.getAsJsonObject("textures").getAsJsonObject("SKIN");
            JsonObject metadata = skin == null ? null : skin.getAsJsonObject("metadata");
            return metadata != null && metadata.has("model") && metadata.get("model").getAsString().equals("slim") ? "slim" : "classic";
        } catch (RuntimeException e) {
            return "classic";
        }
    }

    /** Checks it is a valid skin PNG and returns its arms: "slim" or "classic". */
    static String validate(byte[] png) throws IOException {
        if (png.length > MAX_PNG_BYTES) throw new SkinException("error.too-big");
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(png))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new SkinException("error.not-image");
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                if (!"png".equalsIgnoreCase(reader.getFormatName())) throw new SkinException("error.not-png");
                // Reading the size before decoding stops huge images from eating the RAM.
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w != 64 || (h != 64 && h != 32)) throw new SkinException("error.bad-size", "width", w, "height", h);
                BufferedImage image = reader.read(0);
                // Slim arms are 1 px thinner: x=54 of the back face stays transparent.
                return h == 64 && (image.getRGB(54, 20) >>> 24) == 0 ? "slim" : "classic";
            } finally {
                reader.dispose();
            }
        }
    }

    private Textures copy(String name, String other) throws IOException, InterruptedException {
        Textures textures = load(other, true);
        byte[] png = readPng(skinFile(other));
        writeAtomic(skinFile(name), png);
        remember(name, png, textures, "copy:" + other);
        return textures;
    }

    /** Copies a premium account's skin: Mojang already signed it, MineSkin is not needed. */
    private Textures fromPremium(String name, String premium) throws IOException, InterruptedException {
        String id = premium;
        if (NAME.matcher(premium).matches()) {
            HttpResponse<String> lookup = get("https://api.minecraftservices.com/minecraft/profile/lookup/name/" + premium);
            if (lookup.statusCode() == 404 || lookup.statusCode() == 204) throw new SkinException("error.premium-not-found", "name", premium);
            id = json(lookup, "Mojang").get("id").getAsString();
        }
        HttpResponse<String> response = get("https://sessionserver.mojang.com/session/minecraft/profile/" + id + "?unsigned=false");
        if (response.statusCode() == 204 || response.statusCode() == 404) throw new SkinException("error.premium-not-found", "name", premium);
        JsonObject profile = json(response, "Mojang");
        String premiumName = profile.get("name").getAsString();
        for (JsonElement element : profile.getAsJsonArray("properties")) {
            JsonObject property = element.getAsJsonObject();
            if (!property.get("name").getAsString().equals("textures")) continue;
            Textures textures = new Textures(property.get("value").getAsString(), property.get("signature").getAsString());
            JsonObject decoded = JsonParser.parseString(new String(Base64.getDecoder().decode(textures.value()), StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject skin = decoded.getAsJsonObject("textures").getAsJsonObject("SKIN");
            if (skin == null) break;
            return store(name, skin.get("url").getAsString(), textures, null, "premium:" + premiumName);
        }
        throw new SkinException("error.default-skin", "name", premiumName);
    }

    /**
     * Downloads the signed image from textures.minecraft.net and saves it as the player's PNG.
     * If MineSkin guessed the arms wrong (classic/slim) it is signed again with the right ones.
     */
    private Textures store(String name, String textureUrl, Textures textures, String variant, String source) throws IOException, InterruptedException {
        URI uri = URI.create(textureUrl);
        if (!"textures.minecraft.net".equalsIgnoreCase(uri.getHost())) throw new SkinException("error.unexpected");
        HttpResponse<InputStream> response = http.send(request("https://textures.minecraft.net" + uri.getPath()), HttpResponse.BodyHandlers.ofInputStream());
        byte[] png;
        try (InputStream in = response.body()) {
            if (response.statusCode() != 200) throw new SkinException("error.service-http", "service", "Mojang", "code", response.statusCode());
            png = in.readNBytes(MAX_PNG_BYTES + 1);
        }
        String detected = validate(png);
        writeAtomic(skinFile(name), png);
        // No model in the textures ("unknown") means Minecraft uses classic arms.
        if (variant != null && !(variant.equals("slim") ? "slim" : "classic").equals(detected)) {
            String dataUrl = "data:image/png;base64," + Base64.getEncoder().encodeToString(png);
            textures = mineSkin.generate(dataUrl, detected).textures();
        }
        remember(name, png, textures, source);
        return textures;
    }

    /** Saves the signature, a library copy of the image and the history entry. */
    private void remember(String name, byte[] png, Textures textures, String source) throws IOException {
        String hash = hash(png);
        JsonObject json = new JsonObject();
        json.addProperty("value", textures.value());
        json.addProperty("signature", textures.signature());
        writeAtomic(root().resolve("cache").resolve(hash + ".json"), json.toString().getBytes(StandardCharsets.UTF_8));
        Path library = root().resolve("library").resolve(hash + ".png");
        if (!Files.exists(library)) writeAtomic(library, png);
        history.record(name, hash, source);
    }

    private static byte[] readPng(Path file) throws IOException {
        if (Files.size(file) > MAX_PNG_BYTES) throw new SkinException("error.too-big");
        return Files.readAllBytes(file);
    }

    private HttpResponse<String> get(String url) throws IOException, InterruptedException {
        return http.send(request(url), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest request(String url) {
        return HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", plugin.userAgent())
                .GET().build();
    }

    private static JsonObject json(HttpResponse<String> response, String service) throws IOException {
        if (response.statusCode() == 429) throw new SkinException("error.service-busy", "service", service);
        if (response.statusCode() != 200) throw new SkinException("error.service-http", "service", service, "code", response.statusCode());
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    static String hash(byte[] png) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(png));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // Write to a temp file and move it: another server of the network never reads a half-written file.
    static void writeAtomic(Path target, byte[] data) throws IOException {
        Files.createDirectories(target.getParent());
        Path tmp = Files.createTempFile(target.getParent(), "offlineskins", ".tmp");
        try {
            Files.write(tmp, data);
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
