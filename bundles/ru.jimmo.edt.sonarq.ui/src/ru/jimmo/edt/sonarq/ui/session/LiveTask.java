/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import ru.jimmo.edt.sonarq.core.merge.SourceText;

/**
 * One text for the live engine.
 *
 * <p>The analysed and the current text of a module go to the engine as two tasks. The answer for the older one does not
 * depend on what the user types, so it is not lost when he goes on typing.
 *
 * @param path the project-relative path of the module, not {@code null}
 * @param modulePath the path inside the mirror, not {@code null}
 * @param text the text, not {@code null}
 * @param current whether it is the current text; otherwise it is one the server analysed
 */
record LiveTask(String path, String modulePath, SourceText text, boolean current)
{
    /**
     * @param text a text, not {@code null}
     * @return the text for the engine, always with the same line delimiters, never {@code null}
     */
    static String join(SourceText text)
    {
        StringBuilder joined = new StringBuilder();
        for (int line = 1; line <= text.size(); line++)
        {
            if (line > 1)
            {
                joined.append('\n');
            }
            joined.append(text.line(line));
        }
        return joined.toString();
    }
}
