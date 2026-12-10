package org.zhw.offlineskins;

import org.junit.jupiter.api.Test;
import org.zhw.offlineskins.SkinHistory.Entry;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SkinHistoryTest {

    @Test
    void newestFirstWithoutDuplicates() {
        List<Entry> list = new ArrayList<>();
        list = SkinHistory.push(list, "a", "link:x", 1, 10);
        list = SkinHistory.push(list, "b", "file", 2, 10);
        list = SkinHistory.push(list, "a", null, 3, 10);
        assertEquals(List.of("a", "b"), list.stream().map(Entry::hash).toList());
        assertEquals("link:x", list.getFirst().source(), "a null source keeps the saved one");
        assertEquals(3, list.getFirst().time());
    }

    @Test
    void dropsOldestButKeepsFavorites() {
        List<Entry> list = new ArrayList<>(List.of(new Entry("fav", "file", 0, true)));
        for (int i = 0; i < 5; i++) list = SkinHistory.push(list, "s" + i, "file", i + 1, 3);
        assertEquals(List.of("s4", "s3", "s2", "fav"), list.stream().map(Entry::hash).toList());
    }

    @Test
    void neverExceedsMenuSize() {
        List<Entry> list = new ArrayList<>();
        for (int i = 0; i < 50; i++) list.add(new Entry("f" + i, "file", i, true));
        assertEquals(SkinHistory.MAX_ENTRIES, SkinHistory.push(list, "new", "file", 99, 18).size());
    }
}
