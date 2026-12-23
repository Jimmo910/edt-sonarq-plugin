/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.analysis;

import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.junit.Test;

/** Tests for {@link ConsoleText}. */
public class ConsoleTextTest
{
    private static final String RUSSIAN = "Ошибка: файл не найден\r\n"; //$NON-NLS-1$
    private static final Charset OEM = Charset.forName("IBM866"); //$NON-NLS-1$

    @Test
    public void utf8OutputIsReadAsUtf8()
    {
        assertEquals(RUSSIAN, ConsoleText.decode(RUSSIAN.getBytes(StandardCharsets.UTF_8), OEM, false));
    }

    @Test
    public void outputThatIsNotUtf8IsReadInTheConsoleEncoding()
    {
        assertEquals(RUSSIAN, ConsoleText.decode(RUSSIAN.getBytes(OEM), OEM, false));
    }

    @Test
    public void everyLineIsReadInItsOwnEncoding()
    {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        output.writeBytes(RUSSIAN.getBytes(StandardCharsets.UTF_8));
        output.writeBytes(RUSSIAN.getBytes(OEM));
        output.writeBytes(RUSSIAN.getBytes(StandardCharsets.UTF_8));

        assertEquals(RUSSIAN.repeat(3), ConsoleText.decode(output.toByteArray(), OEM, false));
    }

    @Test
    public void aCharacterCutAtTheEndIsDroppedAndDoesNotChangeTheEncoding()
    {
        byte[] whole = "Первая\nВторая".getBytes(StandardCharsets.UTF_8); //$NON-NLS-1$
        byte[] cut = Arrays.copyOf(whole, whole.length - 1);

        assertEquals("Первая\nВтора", ConsoleText.decode(cut, OEM, true)); //$NON-NLS-1$
    }

    @Test
    public void russianWindowsConsoleProgramsWriteTheOemCodePage()
    {
        assertEquals(OEM, ConsoleText.consoleCharset("Windows 11", "Cp1251")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    @Test
    public void westernWindowsConsoleProgramsWriteTheOemCodePage()
    {
        assertEquals(Charset.forName("IBM850"), //$NON-NLS-1$
            ConsoleText.consoleCharset("Windows Server 2025", "Cp1252")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    @Test
    public void windowsWithoutASeparateOemCodePageKeepsItsOwn()
    {
        assertEquals(Charset.forName("MS932"), //$NON-NLS-1$
            ConsoleText.consoleCharset("Windows 11", "MS932")); //$NON-NLS-1$ //$NON-NLS-2$
    }

    @Test
    public void otherSystemsUseTheEncodingOfTheLocale()
    {
        assertEquals(Charset.forName("windows-1251"), //$NON-NLS-1$
            ConsoleText.consoleCharset("Linux", "Cp1251")); //$NON-NLS-1$ //$NON-NLS-2$
        assertEquals(StandardCharsets.UTF_8,
            ConsoleText.consoleCharset("Mac OS X", "UTF-8")); //$NON-NLS-1$ //$NON-NLS-2$
    }
}
