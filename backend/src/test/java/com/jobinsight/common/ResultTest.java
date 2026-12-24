package com.jobinsight.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ResultTest {

    @Test
    void successResultShouldContainCode200() {
        Result<String> result = Result.success("ok");
        assertEquals(200, result.getCode());
        assertEquals("success", result.getMessage());
        assertEquals("ok", result.getData());
        assertTrue(result.getTimestamp() > 0);
    }

    @Test
    void failResultShouldContainErrorCodeAndMessage() {
        Result<Void> result = Result.fail(403, "forbidden");
        assertEquals(403, result.getCode());
        assertEquals("forbidden", result.getMessage());
        assertNull(result.getData());
    }
}
