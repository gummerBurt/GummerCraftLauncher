package com.gummer.launcher.manage;

import org.junit.Test;

import static org.junit.Assert.*;

/** 21.12.2026, тікет #567: межі діапазону з «+метаданими». */
public class Ticket567Test {
    @Test
    public void boundWithMetadata() {
        assertEquals(Boolean.FALSE, McRange.maven("[3.2.2+1.20.1]", "3.2.3"));
        assertNull(McRange.maven("[3.2.2+1.20.1]", "3.2.2"));
        assertEquals(Boolean.TRUE, McRange.maven("[3.2.2+1.20.1,)", "3.2.3"));
        assertEquals(Boolean.FALSE, McRange.maven("[3.2.2+1.20.1,)", "3.2.1"));
        assertEquals(Boolean.TRUE, McRange.maven("[1.2]", "1.2.0"));
        assertEquals(Boolean.FALSE, McRange.maven("[1.2,1.3)", "1.3"));
        assertNull(DepRanges.rejecting(java.util.Collections.singletonList(
                new DepRanges.Cond("a", null, "b", null, "[3.2.2+1.20.1]")), DepRanges.modrinthVersion("3.2.2+1.20.1-forge", "1.20.1")));
        assertNotNull(DepRanges.rejecting(java.util.Collections.singletonList(
                new DepRanges.Cond("a", null, "b", null, "[3.2.2+1.20.1]")), "3.2.3+1.20.1"));
    }
}
