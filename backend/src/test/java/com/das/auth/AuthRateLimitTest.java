package com.das.auth;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class AuthRateLimitTest {
    @Test
    void separateLimitPerAddressAndMinute() {
        var limit = new AuthRateLimit();
        for (int i=0;i<12;i++) assertTrue(limit.allow("127.0.0.1",61));
        assertFalse(limit.allow("127.0.0.1",119));
        assertTrue(limit.allow("127.0.0.2",119));
        assertTrue(limit.allow("127.0.0.1",120));
    }
}
