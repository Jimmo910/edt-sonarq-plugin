/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.util.EnumSet;
import java.util.Set;

import org.eclipse.jface.dialogs.IDialogSettings;

import ru.jimmo.edt.sonarq.ui.issues.Grouping;
import ru.jimmo.edt.sonarq.ui.issues.IssuesTab;
import ru.jimmo.edt.sonarq.ui.issues.SeverityGroup;
import ru.jimmo.edt.sonarq.ui.issues.ViewChoices;

/** Keeps what the user chose in the issues view: the tab, the grouping, the hidden severities and the project. */
final class ViewSettings
{
    private static final String SECTION = "issuesView"; //$NON-NLS-1$

    private static final String TAB = "tab"; //$NON-NLS-1$

    private static final String GROUPING = "grouping"; //$NON-NLS-1$

    private static final String HIDDEN = "hiddenSeverities"; //$NON-NLS-1$

    private static final String PROJECT = "project"; //$NON-NLS-1$

    private final IDialogSettings section;

    /**
     * @param settings the settings of the plug-in, not {@code null}
     */
    ViewSettings(IDialogSettings settings)
    {
        IDialogSettings known = settings.getSection(SECTION);
        section = known != null ? known : settings.addNewSection(SECTION);
    }

    /**
     * @return the choices of the last time, the defaults for what is not known, never {@code null}
     */
    ViewChoices choices()
    {
        Set<SeverityGroup> hidden = EnumSet.noneOf(SeverityGroup.class);
        String[] names = section.getArray(HIDDEN);
        for (String name : names != null ? names : new String[0])
        {
            SeverityGroup severity = valueOf(SeverityGroup.class, name, null);
            if (severity != null)
            {
                hidden.add(severity);
            }
        }
        ViewChoices initial = ViewChoices.DEFAULT;
        return new ViewChoices(valueOf(IssuesTab.class, section.get(TAB), initial.tab()), initial.search(), hidden,
            valueOf(Grouping.class, section.get(GROUPING), initial.grouping()), initial.expansion());
    }

    private static <E extends Enum<E>> E valueOf(Class<E> type, String name, E otherwise)
    {
        for (E value : type.getEnumConstants())
        {
            if (value.name().equals(name))
            {
                return value;
            }
        }
        return otherwise;
    }

    /**
     * @param choices what the user chose, not {@code null}; the search text is not kept
     */
    void store(ViewChoices choices)
    {
        section.put(TAB, choices.tab().name());
        section.put(GROUPING, choices.grouping().name());
        section.put(HIDDEN, choices.hidden().stream().map(SeverityGroup::name).sorted().toArray(String[]::new));
    }

    /**
     * @return the name of the project shown last, or {@code null}
     */
    String project()
    {
        return section.get(PROJECT);
    }

    /**
     * @param name the name of the shown project, not {@code null}
     */
    void storeProject(String name)
    {
        section.put(PROJECT, name);
    }
}
