/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.ArrayList;
import java.util.List;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.LiveMode;
import ru.jimmo.edt.sonarq.core.merge.LiveState;

/**
 * How far the live analysis of some modules got. Modules that are not analysed live are not counted.
 *
 * @param checked the modules with a complete and current result
 * @param awaited the modules whose result is awaited
 * @param broken the modules whose text could not be analysed
 * @param changedLines the modules where live issues are known only for changed lines
 * @param notComparable the modules whose live issues are not shown
 */
record Coverage(int checked, int awaited, int broken, int changedLines, int notComparable)
{
    /**
     * @param files the modules, not {@code null}
     * @return the counts, never {@code null}
     */
    static Coverage of(List<FileIssues> files)
    {
        int checked = 0;
        int awaited = 0;
        int broken = 0;
        int changedLines = 0;
        int notComparable = 0;
        for (FileIssues file : files)
        {
            boolean limited = file.liveMode() == LiveMode.CHANGED_LINES || file.liveMode() == LiveMode.NOT_COMPARABLE;
            if (file.liveState() == LiveState.PENDING || file.liveState() == LiveState.STALE
                || file.stale() && file.liveState() != LiveState.FAILED)
            {
                awaited++;
            }
            else if (file.liveState() == LiveState.FAILED && (file.stale() || !limited))
            {
                broken++;
            }
            else if (file.liveMode() == LiveMode.CHANGED_LINES)
            {
                changedLines++;
            }
            else if (file.liveMode() == LiveMode.NOT_COMPARABLE)
            {
                notComparable++;
            }
            else if (file.liveState() == LiveState.COMPLETE)
            {
                checked++;
            }
        }
        return new Coverage(checked, awaited, broken, changedLines, notComparable);
    }

    /** The modules without a complete and current result. */
    int unfinished()
    {
        return awaited + broken;
    }

    /** The modules that could not be compared with the server. */
    int notCompared()
    {
        return changedLines + notComparable;
    }

    int total()
    {
        return checked + unfinished() + notCompared();
    }

    /** Whether the absence of issues proves something for all the counted modules. */
    boolean full()
    {
        return unfinished() == 0 && notCompared() == 0;
    }

    /**
     * Writes the most important restriction.
     *
     * @param brief whether the place is short
     * @return one sentence, empty when there is no restriction
     */
    String note(boolean brief)
    {
        if (unfinished() > 0)
        {
            return IssuesMessages.format(IssuesMessages.Status_NotFinished,
                IssuesMessages.count(unfinished(), IssuesMessages.Plural_ModulesOf));
        }
        return notCompared() == 0 ? "" : IssuesMessages.format( //$NON-NLS-1$
            brief ? IssuesMessages.Status_NotComparedShort : IssuesMessages.Status_NotCompared, notCompared());
    }

    /**
     * @return what the restrictions mean for the list, one sentence in a line, empty when there are none
     */
    String hint()
    {
        List<String> lines = new ArrayList<>();
        if (unfinished() > 0)
        {
            lines.add(IssuesMessages.Hint_NotFinished);
        }
        if (changedLines > 0)
        {
            lines.add(IssuesMessages.format(IssuesMessages.Hint_ChangedLines, changedLines));
        }
        if (notComparable > 0)
        {
            lines.add(IssuesMessages.format(IssuesMessages.Hint_NotComparable, notComparable));
        }
        return String.join("\n", lines); //$NON-NLS-1$
    }
}
