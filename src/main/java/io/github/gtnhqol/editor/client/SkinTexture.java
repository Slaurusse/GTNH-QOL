package io.github.gtnhqol.editor.client;

import java.util.Collections;
import java.util.Map;

/** The URL and arm model describe one skin and must stay together in memory and on disk. */
final class SkinTexture {

    final String url;
    final boolean slim;

    SkinTexture(String url, String model) {
        String secure = url == null ? "" : url.replace("http://", "https://");
        if (!secure.matches("https://textures\\.minecraft\\.net/texture/[a-fA-F0-9]{32,128}"))
            throw new IllegalArgumentException("Invalid skin URL");
        this.url = secure;
        this.slim = "slim".equals(model);
    }

    String model() {
        return slim ? "slim" : "default";
    }

    Map<String, String> metadata() {
        return Collections.singletonMap("model", model());
    }

    static boolean isDefault(String domain, String path) {
        return "minecraft".equals(domain)
                && ("textures/entity/steve.png".equals(path)
                        || path.startsWith("textures/entity/player/wide/")
                        || path.startsWith("textures/entity/player/slim/"));
    }
}
