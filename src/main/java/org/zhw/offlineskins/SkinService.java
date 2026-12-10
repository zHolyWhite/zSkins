package org.zhw.offlineskins;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.entity.Player;
import org.zhw.offlineskins.MineSkinClient.Generated;
import org.zhw.offlineskins.MineSkinClient.Textures;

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
import java.util.Base64;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * skins/&lt;nombre&gt;.png es la fuente de verdad. cache/&lt;sha256&gt;.json guarda su firma,
 * así una imagen solo se firma una vez aunque la usen varios jugadores o varios servidores.
 */
final class SkinService {

    static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{3,16}");
    static final Pattern UUID = Pattern.compile("[0-9a-fA-F]{8}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{12}");
    static final int MAX_PNG_BYTES = 256 * 1024;

    private static final Pattern NAMEMC_PROFILE = Pattern.compile("/profile/([^/.?#]+)");
    private static final Pattern NAMEMC_SKIN = Pattern.compile("/skin/([A-Za-z0-9]+)");
    private static final Pattern SKINDEX_SKIN = Pattern.compile("/skin/(\\d+)");

    /** Lo que escribió el jugador: un jugador premium (nombre o UUID) o un enlace a una imagen. */
    record Source(String premium, String imageUrl) {}

    final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final OfflineSkins plugin;
    private final MineSkinClient mineSkin;

    SkinService(OfflineSkins plugin, MineSkinClient mineSkin) {
        this.plugin = plugin;
        this.mineSkin = mineSkin;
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
     * Texturas del PNG del jugador, o null si no tiene PNG.
     * Con generate=false solo mira la caché (rápido, para el login) y devuelve null si falta.
     * Bloqueante: nunca llamar desde el hilo principal.
     */
    Textures load(String name, boolean generate) throws IOException, InterruptedException {
        if (!hasSkin(name)) return null;
        Path file = skinFile(name);
        if (Files.size(file) > MAX_PNG_BYTES) throw new IOException(file.getFileName() + " pesa más de 256 KB");
        byte[] png = Files.readAllBytes(file);

        Path cache = cacheFile(png);
        if (Files.isRegularFile(cache)) {
            JsonObject json = JsonParser.parseString(Files.readString(cache)).getAsJsonObject();
            return new Textures(json.get("value").getAsString(), json.get("signature").getAsString());
        }
        if (!generate) return null;

        String dataUrl = "data:image/png;base64," + Base64.getEncoder().encodeToString(png);
        Textures textures = mineSkin.generate(dataUrl, validate(png)).textures();
        writeCache(cache, textures);
        return textures;
    }

    /**
     * /skin &lt;entrada&gt;: guarda la skin como skins/&lt;nombre&gt;.png (solo cambia la imagen) y devuelve sus texturas.
     * Bloqueante: nunca llamar desde el hilo principal.
     */
    Textures set(String name, String input) throws IOException, InterruptedException {
        if (!NAME.matcher(name).matches()) throw new IOException("Tu nombre no es válido para guardar skins");
        Source source = parse(input);
        if (source.premium() != null) return fromPremium(name, source.premium());

        Generated generated;
        try {
            generated = mineSkin.generate(source.imageUrl(), null);
        } catch (IOException e) {
            throw new IOException("No pude sacar una skin de ese enlace (" + e.getMessage()
                    + "). Prueba con el enlace de descarga del .png o con el nombre de un jugador premium.");
        }
        return store(name, generated.skinUrl(), generated.textures(), generated.variant());
    }

    /** Entiende nombres premium, UUIDs, perfiles y skins de NameMC, skins de Skindex y enlaces directos. */
    static Source parse(String input) throws IOException {
        input = input.trim();
        if (NAME.matcher(input).matches()) return new Source(input, null);
        if (UUID.matcher(input).matches()) return new Source(input.replace("-", ""), null);

        URI uri;
        try {
            uri = new URI(input.contains("://") ? input : "https://" + input);
        } catch (URISyntaxException e) {
            throw new IOException("Escribe el nombre de un jugador premium o un enlace a una skin");
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        if (uri.getHost() == null || !uri.getHost().contains(".") || !(scheme.equals("https") || scheme.equals("http"))) {
            throw new IOException("Escribe el nombre de un jugador premium o un enlace a una skin");
        }
        String host = "." + uri.getHost().toLowerCase(Locale.ROOT); // ".es.namemc.com": acepta subdominios de idioma
        String path = uri.getPath() == null ? "" : uri.getPath();

        if (host.endsWith(".namemc.com")) {
            Matcher m = NAMEMC_PROFILE.matcher(path);
            if (m.find()) return parse(m.group(1)); // namemc.com/profile/Notch.1 → Notch
            m = NAMEMC_SKIN.matcher(path);
            if (m.find()) return new Source(null, "https://s.namemc.com/i/" + m.group(1) + ".png");
            throw new IOException("Usa el enlace de una skin o de un perfil de NameMC");
        }
        if (host.endsWith(".minecraftskins.com")) {
            Matcher m = SKINDEX_SKIN.matcher(path);
            if (m.find()) return new Source(null, "https://www.minecraftskins.com/skin/download/" + m.group(1));
            throw new IOException("Usa el enlace de una skin de Skindex (minecraftskins.com/skin/...)");
        }
        return new Source(null, uri.toString());
    }

    void apply(Player player, Textures textures) {
        player.getScheduler().run(plugin, task -> {
            PlayerProfile profile = player.getPlayerProfile();
            profile.setProperty(new ProfileProperty("textures", textures.value(), textures.signature()));
            player.setPlayerProfile(profile); // Paper reenvía al jugador a todos, incluido él mismo
        }, null);
    }

    /** Copia la skin de una cuenta premium: Mojang ya la firma, no hace falta MineSkin. */
    private Textures fromPremium(String name, String premium) throws IOException, InterruptedException {
        String id = premium;
        if (NAME.matcher(premium).matches()) {
            HttpResponse<String> lookup = get("https://api.minecraftservices.com/minecraft/profile/lookup/name/" + premium);
            if (lookup.statusCode() == 404 || lookup.statusCode() == 204) {
                throw new IOException("No existe ningún jugador premium llamado " + premium);
            }
            id = json(lookup, "Mojang").get("id").getAsString();
        }
        JsonObject profile = json(get("https://sessionserver.mojang.com/session/minecraft/profile/" + id + "?unsigned=false"), "Mojang");
        for (JsonElement element : profile.getAsJsonArray("properties")) {
            JsonObject property = element.getAsJsonObject();
            if (!property.get("name").getAsString().equals("textures")) continue;
            Textures textures = new Textures(property.get("value").getAsString(), property.get("signature").getAsString());
            JsonObject decoded = JsonParser.parseString(new String(Base64.getDecoder().decode(textures.value()), StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject skin = decoded.getAsJsonObject("textures").getAsJsonObject("SKIN");
            if (skin == null) break;
            return store(name, skin.get("url").getAsString(), textures, null);
        }
        throw new IOException(profile.get("name").getAsString() + " usa la skin por defecto de Minecraft");
    }

    /**
     * Baja la imagen firmada de textures.minecraft.net y la guarda como el PNG del jugador.
     * Si MineSkin eligió mal el modelo de brazos (classic/slim), se vuelve a firmar con el correcto.
     */
    private Textures store(String name, String textureUrl, Textures textures, String variant) throws IOException, InterruptedException {
        URI uri = URI.create(textureUrl);
        if (!"textures.minecraft.net".equalsIgnoreCase(uri.getHost())) throw new IOException("Respuesta inesperada: la skin no está en Mojang");
        HttpResponse<InputStream> response = http.send(request("https://textures.minecraft.net" + uri.getPath()), HttpResponse.BodyHandlers.ofInputStream());
        byte[] png;
        try (InputStream in = response.body()) {
            if (response.statusCode() != 200) throw new IOException("No se pudo bajar la skin de Mojang (HTTP " + response.statusCode() + ")");
            png = in.readNBytes(MAX_PNG_BYTES + 1);
        }
        String detected = validate(png);
        writeAtomic(skinFile(name), png);
        // Sin modelo indicado ("unknown"), Minecraft usa brazos clásicos.
        if (variant != null && !(variant.equals("slim") ? "slim" : "classic").equals(detected)) return load(name, true);
        writeCache(cacheFile(png), textures);
        return textures;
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
        if (response.statusCode() == 429) throw new IOException(service + " está saturado, intenta en un minuto");
        if (response.statusCode() != 200) throw new IOException(service + " respondió HTTP " + response.statusCode());
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    /** Comprueba que sea un PNG de skin válido y devuelve su variante: "slim" o "classic". */
    static String validate(byte[] png) throws IOException {
        if (png.length > MAX_PNG_BYTES) throw new IOException("La imagen pesa más de 256 KB");
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(png))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new IOException("El archivo no es una imagen");
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                if (!"png".equalsIgnoreCase(reader.getFormatName())) throw new IOException("La skin debe ser PNG");
                // Leer las medidas antes de decodificar evita imágenes gigantes que agoten la RAM.
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w != 64 || (h != 64 && h != 32)) {
                    throw new IOException("La skin debe medir 64x64 o 64x32 (mide " + w + "x" + h + ")");
                }
                BufferedImage image = reader.read(0);
                // En las skins slim el brazo es 1 px más angosto: x=54 de la cara trasera queda transparente.
                return h == 64 && (image.getRGB(54, 20) >>> 24) == 0 ? "slim" : "classic";
            } finally {
                reader.dispose();
            }
        }
    }

    private Path cacheFile(byte[] png) {
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(png));
            return root().resolve("cache").resolve(hash + ".json");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void writeCache(Path cache, Textures textures) throws IOException {
        JsonObject json = new JsonObject();
        json.addProperty("value", textures.value());
        json.addProperty("signature", textures.signature());
        writeAtomic(cache, json.toString().getBytes(StandardCharsets.UTF_8));
    }

    // Escribir a un temporal y mover: otro servidor de la red nunca lee un archivo a medias.
    private static void writeAtomic(Path target, byte[] data) throws IOException {
        Files.createDirectories(target.getParent());
        Path tmp = Files.createTempFile(target.getParent(), "kzss", ".tmp");
        try {
            Files.write(tmp, data);
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
