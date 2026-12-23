/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.analysis;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Turns the output of a console program into text. A program does not say how it encoded it: many write UTF-8, while
 * a native Windows program writes the OEM code page, which {@link Charset#defaultCharset()} never names.
 */
public final class ConsoleText
{
    /** The OEM code page Windows pairs with each ANSI one; where they are not listed here, they are the same. */
    private static final Map<String, String> WINDOWS_OEM = Map.of(
        "windows-1250", "IBM852", //$NON-NLS-1$ //$NON-NLS-2$
        "windows-1251", "IBM866", //$NON-NLS-1$ //$NON-NLS-2$
        "windows-1252", "IBM850", //$NON-NLS-1$ //$NON-NLS-2$
        "windows-1253", "x-IBM737", //$NON-NLS-1$ //$NON-NLS-2$
        "windows-1254", "IBM857", //$NON-NLS-1$ //$NON-NLS-2$
        "windows-1255", "IBM862", //$NON-NLS-1$ //$NON-NLS-2$
        "windows-1257", "IBM775"); //$NON-NLS-1$ //$NON-NLS-2$

    private ConsoleText()
    {
    }

    /**
     * Decodes the output line by line, because what a program printed and what its system added to it may be encoded
     * differently. A line is read as UTF-8 when it is valid UTF-8, which text in a single-byte code page with
     * non-Latin letters practically never is, and in the other encoding when it is not.
     *
     * @param output what the program printed, not {@code null}
     * @param fallback the encoding of a line that is not UTF-8, not {@code null}
     * @param cut whether the end of the output was not kept, so that its last character may be incomplete
     * @return the text, never {@code null}
     */
    public static String decode(byte[] output, Charset fallback, boolean cut)
    {
        StringBuilder text = new StringBuilder(output.length);
        int start = 0;
        while (start < output.length)
        {
            int end = start;
            while (end < output.length && output[end] != '\n')
            {
                end++;
            }
            boolean complete = end < output.length;
            int next = complete ? end + 1 : end;
            text.append(decodeLine(ByteBuffer.wrap(output, start, next - start), fallback, cut && !complete));
            start = next;
        }
        return text.toString();
    }

    private static CharSequence decodeLine(ByteBuffer line, Charset fallback, boolean cut)
    {
        // A new decoder reports malformed input instead of replacing it.
        CharsetDecoder utf8 = StandardCharsets.UTF_8.newDecoder();
        // UTF-8 never gives more characters than it has bytes.
        CharBuffer text = CharBuffer.allocate(line.remaining());
        // While more input is expected, the first bytes of a character at the end are left over and are no error.
        if (utf8.decode(line.duplicate(), text, !cut).isError())
        {
            return fallback.decode(line);
        }
        return text.flip();
    }

    /**
     * @return the encoding console programs of this system write in when it is not UTF-8, never {@code null}
     */
    public static Charset consoleCharset()
    {
        return consoleCharset(System.getProperty("os.name"), //$NON-NLS-1$
            System.getProperty("native.encoding")); //$NON-NLS-1$
    }

    /**
     * Package-private for the headless test fragment.
     *
     * @param osName the name of the operating system, not {@code null}
     * @param nativeEncoding the encoding of the system's locale, on Windows its ANSI code page, not {@code null}
     * @return the encoding, never {@code null}
     */
    static Charset consoleCharset(String osName, String nativeEncoding)
    {
        Charset system = Charset.isSupported(nativeEncoding)
            ? Charset.forName(nativeEncoding) : Charset.defaultCharset();
        String oem = osName.startsWith("Windows") ? WINDOWS_OEM.get(system.name()) : null; //$NON-NLS-1$
        return oem != null && Charset.isSupported(oem) ? Charset.forName(oem) : system;
    }
}
