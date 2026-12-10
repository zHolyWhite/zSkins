package org.zhw.offlineskins;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class SkinServiceTest {

    private static byte[] png(int w, int h, boolean slim) throws IOException {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < w; x++) for (int y = 0; y < h; y++) img.setRGB(x, y, 0xFF336699);
        if (slim) for (int y = 20; y < 32; y++) { img.setRGB(54, y, 0); img.setRGB(55, y, 0); }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    @Test
    void detectsVariant() throws IOException {
        assertEquals("classic", SkinService.validate(png(64, 64, false)));
        assertEquals("slim", SkinService.validate(png(64, 64, true)));
        assertEquals("classic", SkinService.validate(png(64, 32, false)));
    }

    @Test
    void rejectsBadImages() throws IOException {
        assertThrows(IOException.class, () -> SkinService.validate(png(128, 128, false)));
        assertThrows(IOException.class, () -> SkinService.validate("no soy una imagen".getBytes()));
        assertThrows(IOException.class, () -> SkinService.validate(new byte[SkinService.MAX_PNG_BYTES + 1]));
    }

    @Test
    void understandsNamesAndLinks() throws IOException {
        assertEquals(new SkinService.Source("Notch", null, null), SkinService.parse(" Notch "));
        assertEquals(new SkinService.Source("069a79f444e94726a5befca90e38aaf5", null, null), SkinService.parse("069a79f4-44e9-4726-a5be-fca90e38aaf5"));
        assertEquals(new SkinService.Source("Notch", null, null), SkinService.parse("https://namemc.com/profile/Notch.1"));
        assertEquals(new SkinService.Source(null, "https://s.namemc.com/i/abc123def.png", null), SkinService.parse("https://es.namemc.com/skin/abc123def"));
        assertEquals(new SkinService.Source(null, "https://www.minecraftskins.com/skin/download/23456789", null),
                SkinService.parse("https://www.minecraftskins.com/skin/23456789/cool-skin/"));
        assertEquals(new SkinService.Source(null, "https://i.imgur.com/x.png", null), SkinService.parse("i.imgur.com/x.png"));
        assertThrows(SkinException.class, () -> SkinService.parse("hola mundo"));
        assertThrows(SkinException.class, () -> SkinService.parse("ftp://example.com/a.png"));
    }

    @Test
    void readsForcedArms() throws IOException {
        assertEquals(new SkinService.Source(null, "https://i.imgur.com/x.png", "slim"), SkinService.parse("https://i.imgur.com/x.png SLIM"));
        assertEquals(new SkinService.Source(null, "https://s.namemc.com/i/abc.png", "classic"), SkinService.parse("namemc.com/skin/abc classic"));
    }

    @Test
    void readsArmsFromTextures() {
        String slim = Base64.getEncoder().encodeToString("{\"textures\":{\"SKIN\":{\"url\":\"x\",\"metadata\":{\"model\":\"slim\"}}}}".getBytes());
        String classic = Base64.getEncoder().encodeToString("{\"textures\":{\"SKIN\":{\"url\":\"x\"}}}".getBytes());
        assertEquals("slim", SkinService.variantOf(new MineSkinClient.Textures(slim, "")));
        assertEquals("classic", SkinService.variantOf(new MineSkinClient.Textures(classic, "")));
        assertEquals("classic", SkinService.variantOf(new MineSkinClient.Textures("not base64!", "")));
    }

    @Test
    void namesCannotEscapeFolder() {
        assertTrue(SkinService.NAME.matcher("Pepito_123").matches());
        assertFalse(SkinService.NAME.matcher("../config").matches());
        assertFalse(SkinService.NAME.matcher("ab").matches());
    }
}
