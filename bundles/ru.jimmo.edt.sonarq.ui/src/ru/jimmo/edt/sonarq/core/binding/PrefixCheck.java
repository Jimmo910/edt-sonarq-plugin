/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.binding;

/**
 * The result of comparing the file paths of a SonarQube project with the files of an EDT project.
 *
 * @param outcome what the comparison showed, not {@code null}
 * @param prefix the path prefix: the one that matches when passed, otherwise the one computed from git, not
 *     {@code null}
 * @param matched how many compared paths exist in the EDT project
 * @param compared how many server paths were compared
 */
public record PrefixCheck(Outcome outcome, String prefix, int matched, int compared)
{
    /** What a comparison showed. */
    public enum Outcome
    {
        /** Most server paths under the prefix are files of the EDT project. */
        PASSED,
        /** The server has files, but under no prefix do they match the EDT project. */
        FAILED,
        /** The server has no files to compare with: the project has not been analyzed yet. */
        NO_FILES
    }

    /**
     * Tells whether the prefix is proven by real files.
     *
     * @return {@code true} for {@link Outcome#PASSED}
     */
    public boolean passed()
    {
        return outcome == Outcome.PASSED;
    }
}
