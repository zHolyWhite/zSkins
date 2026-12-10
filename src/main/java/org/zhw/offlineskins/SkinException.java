package org.zhw.offlineskins;

import java.io.IOException;

/** An error meant for the player: {@code key} is a path in lang/messages_*.yml, followed by placeholder pairs. */
final class SkinException extends IOException {

    final String key;
    final Object[] placeholders;

    SkinException(String key, Object... placeholders) {
        super(key);
        this.key = key;
        this.placeholders = placeholders;
    }
}
