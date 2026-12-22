/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.util.regex.Pattern;
import java.util.stream.Collectors;

import ru.jimmo.edt.sonarq.core.analysis.SecretScrubber;

/**
 * Why the engine failed. The user-visible text is made by the caller from the reason.
 *
 * @param reason the kind of failure, not {@code null}
 * @param exitCode the exit code of the server process, or {@code null} when it is not known
 * @param detail technical text for a log: the last output of the server or the message of an exception, without
 *     credentials and of limited length, never {@code null}
 */
public record LiveFailure(Reason reason, Integer exitCode, String detail)
{
    /** The kinds of failure. */
    public enum Reason
    {
        /** The process could not be created: no such file, no permission. */
        LAUNCH_FAILED,

        /** The server did not become ready in time. */
        START_TIMEOUT,

        /** The server refused to initialize. */
        INITIALIZE_REJECTED,

        /** The server process ended by itself. */
        CRASHED,

        /** The server ran out of its heap limit. */
        OUT_OF_MEMORY,

        /** The server sent something that is not the protocol. */
        PROTOCOL_ERROR,

        /** The server did not answer an analysis request in time. */
        REQUEST_TIMEOUT
    }

    private static final int MAX_INPUT_CHARS = 16_000;
    private static final int MAX_LINE_CHARS = 1000;
    private static final int HEAD_CHARS = 1000;
    private static final int TAIL_CHARS = 3000;

    /**
     * What a Java process prints about the options it takes from its environment, normally "Picked up NAME: VALUE".
     * They may hold a proxy password. The first name also matches as the end of JDK_JAVA_OPTIONS.
     */
    private static final Pattern OPTIONS_ECHO =
        Pattern.compile("^Picked up |_JAVA_OPTIONS|JAVA_TOOL_OPTIONS"); //$NON-NLS-1$

    /** Cleans the detail. */
    public LiveFailure
    {
        detail = clean(detail);
    }

    /**
     * Removes credentials and limits the length, keeping the beginning and the end.
     *
     * @param text the text, not {@code null}
     * @return the cleaned text, never {@code null}
     */
    private static String clean(String text)
    {
        // Shortened at the ends of lines first: a value without its name would not be recognised as a secret.
        String lines = text.substring(0, Math.min(text.length(), MAX_INPUT_CHARS)).lines()
            .filter(line -> !OPTIONS_ECHO.matcher(line).find())
            .map(line -> line.substring(0, Math.min(line.length(), MAX_LINE_CHARS)))
            .collect(Collectors.joining("\n")); //$NON-NLS-1$
        String scrubbed = SecretScrubber.scrub(lines);
        if (scrubbed.length() <= HEAD_CHARS + TAIL_CHARS)
        {
            return scrubbed;
        }
        return scrubbed.substring(0, HEAD_CHARS) + "\n...\n" //$NON-NLS-1$
            + scrubbed.substring(scrubbed.length() - TAIL_CHARS);
    }
}
