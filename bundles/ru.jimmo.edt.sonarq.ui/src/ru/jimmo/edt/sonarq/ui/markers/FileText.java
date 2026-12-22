/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.markers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.Platform;

/**
 * The saved text of a file, without a byte order mark, so that its offsets are those of the editor's document.
 *
 * @param text the text, not {@code null}
 * @param stamp the modification stamp the file had before it was read
 */
public record FileText(String text, long stamp)
{
    private static final String BYTE_ORDER_MARK = "\uFEFF"; //$NON-NLS-1$

    /**
     * @param file the file, not {@code null}
     * @return its text, or {@code null} when it cannot be read; the reason is logged
     */
    public static FileText read(IFile file)
    {
        long stamp = file.getModificationStamp();
        try (InputStream stream = file.getContents(true))
        {
            String text = new String(stream.readAllBytes(), Charset.forName(file.getCharset()));
            return new FileText(text.startsWith(BYTE_ORDER_MARK) ? text.substring(1) : text, stamp);
        }
        catch (CoreException | IOException | IllegalArgumentException e)
        {
            Platform.getLog(FileText.class).warn(e.getMessage(), e);
            return null;
        }
    }
}
