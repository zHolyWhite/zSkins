package org.zhw.zskins;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * players/&lt;name&gt;.json: the skins each player has worn, newest first.
 * Every entry points to library/&lt;hash&gt;.png and cache/&lt;hash&gt;.json, so going back to one is instant.
 */
final class SkinHistory {

    /** Most entries a player can keep: the menu shows them all on 4 rows. */
    static final int MAX_ENTRIES = 36;

    /** source: "premium:&lt;name&gt;", "link:&lt;url&gt;", "copy:&lt;player&gt;" or "file". */
    record Entry(String hash, String source, long time, boolean favorite) {}

    private record Data(List<Entry> history) {}

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Supplier<Path> folder;
    private final IntSupplier limit;
    private final Logger logger;

    SkinHistory(Supplier<Path> folder, IntSupplier limit, Logger logger) {
        this.folder = folder;
        this.limit = limit;
        this.logger = logger;
    }

    synchronized List<Entry> get(String name) throws IOException {
        Path file = file(name);
        if (!Files.isRegularFile(file)) return new ArrayList<>();
        try {
            Data data = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Data.class);
            return data == null || data.history() == null ? new ArrayList<>() : new ArrayList<>(data.history());
        } catch (JsonParseException e) {
            // A broken file must not lock the player out of the menu: start over and keep a copy.
            logger.warning("Corrupted " + file + ", renamed to .broken: " + e.getMessage());
            Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return new ArrayList<>();
        }
    }

    /** For the menu: favorites first, then newest first. */
    List<Entry> sorted(String name) throws IOException {
        List<Entry> entries = get(name);
        entries.sort(Comparator.comparing(Entry::favorite).reversed().thenComparing(Comparator.comparingLong(Entry::time).reversed()));
        return entries;
    }

    synchronized void record(String name, String hash, String source) throws IOException {
        save(name, push(get(name), hash, source, System.currentTimeMillis(), limit.getAsInt()));
    }

    /** Returns the new favorite state. */
    synchronized boolean toggleFavorite(String name, String hash) throws IOException {
        List<Entry> entries = get(name);
        boolean favorite = false;
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (e.hash().equals(hash)) {
                favorite = !e.favorite();
                entries.set(i, new Entry(e.hash(), e.source(), e.time(), favorite));
            }
        }
        save(name, entries);
        return favorite;
    }

    synchronized void remove(String name, String hash) throws IOException {
        List<Entry> entries = get(name);
        entries.removeIf(e -> e.hash().equals(hash));
        save(name, entries);
    }

    /**
     * Moves (or adds) hash to the front. A null source keeps the one already saved.
     * Old non-favorite entries are dropped past the limit; favorites only count against MAX_ENTRIES.
     */
    static List<Entry> push(List<Entry> entries, String hash, String source, long now, int limit) {
        List<Entry> result = new ArrayList<>(entries);
        Entry previous = null;
        for (Entry e : result) if (e.hash().equals(hash)) previous = e;
        result.removeIf(e -> e.hash().equals(hash));
        String finalSource = source != null ? source : previous != null ? previous.source() : "file";
        result.add(0, new Entry(hash, finalSource, now, previous != null && previous.favorite()));

        int max = Math.max(1, Math.min(limit, MAX_ENTRIES));
        long regular = result.stream().filter(e -> !e.favorite()).count();
        for (int i = result.size() - 1; i > 0 && regular > max; i--) {
            if (!result.get(i).favorite()) {
                result.remove(i);
                regular--;
            }
        }
        while (result.size() > MAX_ENTRIES) result.remove(result.size() - 1);
        return result;
    }

    private void save(String name, List<Entry> entries) throws IOException {
        SkinService.writeAtomic(file(name), GSON.toJson(new Data(entries)).getBytes(StandardCharsets.UTF_8));
    }

    private Path file(String name) throws SkinException {
        if (!SkinService.NAME.matcher(name).matches()) throw new SkinException("error.invalid-name");
        return folder.get().resolve("players").resolve(name + ".json");
    }
}
