package com.projectmidterm.common;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

public final class ProtocolUtil {
    private ProtocolUtil() {
    }

    public static String encode(String text) {
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    public static String decode(String encoded) {
        return new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
    }

    public static String[] split(String line) {
        return line.split("\\|", -1);
    }
}
