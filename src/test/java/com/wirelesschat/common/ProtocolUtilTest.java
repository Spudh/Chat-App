package com.wirelesschat.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ProtocolUtilTest {
    @Test
    void roundTripsUnicodeAndProtocolDelimiters() {
        String message = "Merhaba | dünya\nHello!";

        assertEquals(message, ProtocolUtil.decode(ProtocolUtil.encode(message)));
    }

    @Test
    void splitPreservesAnEmptyFinalField() {
        assertArrayEquals(new String[]{"MSG", ""}, ProtocolUtil.split("MSG|"));
    }

}
