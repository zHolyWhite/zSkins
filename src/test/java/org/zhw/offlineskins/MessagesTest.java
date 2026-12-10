package org.zhw.offlineskins;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class MessagesTest {

    private static YamlConfiguration load(String code) throws IOException {
        try (InputStream in = MessagesTest.class.getResourceAsStream("/lang/messages_" + code + ".yml")) {
            assertNotNull(in, code);
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    @Test
    void everyLanguageHasTheSameKeys() throws IOException {
        Set<String> english = load("en").getKeys(true);
        for (String code : Messages.BUNDLED) assertEquals(english, load(code).getKeys(true), code);
    }

    @Test
    void everyKeyUsedInCodeExists() throws IOException {
        YamlConfiguration english = load("en");
        Pattern key = Pattern.compile("\"((?:skin|error|admin|menu|update|variant|source)\\.[a-z.-]+)\"");
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                Matcher m = key.matcher(Files.readString(file));
                while (m.find()) assertTrue(english.contains(m.group(1)), m.group(1) + " in " + file.getFileName());
            }
        }
    }
}
