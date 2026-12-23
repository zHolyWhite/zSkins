package org.zhw.zskins;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SkinCommandsTest {

    private static List<String> suggest(boolean admin, String... args) {
        return SkinCommands.suggest(admin, args, List.of("Pepito", "Ana"));
    }

    @Test
    void playerSuggestions() {
        assertEquals(List.of("menu", "help", "update", "clear", "Pepito", "Ana", "https://"), suggest(false, ""));
        assertEquals(List.of("Pepito"), suggest(false, "pe"));
        assertEquals(List.of("slim"), suggest(false, "https://x.com/a.png", "s"));
        assertEquals(List.of(), suggest(false, "clear", ""));
        assertEquals(List.of(), suggest(false, "a", "slim", ""));
    }

    @Test
    void adminSuggestions() {
        assertEquals(List.of("clear", "cooldown"), suggest(true, "c"));
        assertEquals(List.of("Pepito", "Ana"), suggest(true, "info", ""));
        assertEquals(List.of(), suggest(true, "cooldown", ""));
        assertEquals(List.of("Pepito", "Ana", "https://"), suggest(true, "set", "Pepito", ""));
        assertEquals(List.of("classic"), suggest(true, "set", "Pepito", "Notch", "c"));
        assertEquals(List.of(), suggest(true, "info", "Pepito", ""));
    }
}
