/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Tests the cleaning of {@link LiveFailure#detail()}. */
public class LiveFailureTest
{
    private static final String SECRET = "s3cr3t";

    private static String detail(String text)
    {
        return new LiveFailure(LiveFailure.Reason.CRASHED, null, text).detail();
    }

    @Test
    public void dropsTheEchoOfJavaOptions()
    {
        assertEquals("first\nlast", detail("first\n"
            + "Picked up _JAVA_OPTIONS: -Dproxy.word=" + SECRET + " -Xmx1g\r\n"
            + "Picked up JAVA_TOOL_OPTIONS: " + SECRET + "\n"
            + "NOTE: Picked up JDK_JAVA_OPTIONS: " + SECRET + "\n"
            + "last"));
    }

    @Test
    public void redactsCredentials()
    {
        String detail = detail("cannot start -Dhttp.proxyPassword=" + SECRET + "\nhttp://user:" + SECRET + "@proxy/");
        assertFalse(detail, detail.contains(SECRET));
        assertTrue(detail, detail.startsWith("cannot start -Dhttp.proxyPassword=***"));
    }

    @Test
    public void limitsTheLength()
    {
        String detail = detail("the reason\n" + "a line of a log\n".repeat(800) + "the end");
        assertTrue(detail.length() < 5000);
        assertTrue(detail.startsWith("the reason\n"));
        assertTrue(detail.endsWith("\nthe end"));
        assertTrue(detail("x".repeat(1_000_000)).length() < 5000);
    }
}
