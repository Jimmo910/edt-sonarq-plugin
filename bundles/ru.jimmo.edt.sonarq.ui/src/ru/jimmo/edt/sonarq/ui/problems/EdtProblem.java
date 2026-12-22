/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.problems;

import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/**
 * An issue as EDT's own view "Configuration Problems" shows it.
 *
 * @param line the 1-based line
 * @param offset the offset of the first character in the saved text
 * @param length the number of characters
 * @param level how severe it is, not {@code null}
 * @param message the text, which names SonarQube as the source, not {@code null}
 */
record EdtProblem(int line, int offset, int length, Level level, String message)
{
    /** The levels of EDT an issue may have. Those of an error and of a blocking problem are left to EDT itself. */
    enum Level
    {
        /** Blocker and critical issues. */
        CRITICAL,
        /** Major issues. */
        MAJOR,
        /** Minor issues. */
        MINOR,
        /** Infos. */
        TRIVIAL;

        /**
         * @param severity the severity of an issue, not {@code null}
         * @return its level, never {@code null}
         */
        static Level of(SonarSeverity severity)
        {
            return switch (severity)
            {
                case BLOCKER, CRITICAL -> CRITICAL;
                case MAJOR -> MAJOR;
                case MINOR -> MINOR;
                case INFO -> TRIVIAL;
            };
        }
    }
}
