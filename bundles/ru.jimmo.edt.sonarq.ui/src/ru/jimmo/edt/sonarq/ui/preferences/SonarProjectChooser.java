/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.jface.action.LegacyActionTools;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.dialogs.ElementListSelectionDialog;
import org.eclipse.ui.dialogs.FilteredList;

import ru.jimmo.edt.sonarq.core.binding.BindingCandidate;
import ru.jimmo.edt.sonarq.ui.Messages;

/** Lets the user choose one of the found SonarQube projects, best matches first. */
final class SonarProjectChooser extends ElementListSelectionDialog
{
    private final Comparator<String> order;

    SonarProjectChooser(Shell parent, String question, List<BindingCandidate> candidates)
    {
        super(parent, new LabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                return label((BindingCandidate)element);
            }
        });
        order = order(candidates);
        setTitle(Messages.PropertyPage_ChooseTitle);
        setMessage(LegacyActionTools.escapeMnemonics(question));
        setMultipleSelection(false);
        setElements(candidates.toArray());
        setInitialSelections(candidates.get(0));
    }

    /**
     * Opens the dialog.
     *
     * @return the chosen project, or {@code null} when the dialog was cancelled
     */
    BindingCandidate choose()
    {
        return open() == OK ? (BindingCandidate)getFirstResult() : null;
    }

    /** The list sorts its labels alphabetically unless told otherwise. */
    @Override
    protected FilteredList createFilteredList(Composite parent)
    {
        FilteredList list = super.createFilteredList(parent);
        list.setComparator(order);
        return list;
    }

    /**
     * Returns the text of a project in the list.
     *
     * @param candidate the project, not {@code null}
     * @return the name with the key, never {@code null}
     */
    static String label(BindingCandidate candidate)
    {
        return candidate.name() + " (" + candidate.key() + ')'; //$NON-NLS-1$
    }

    /**
     * Returns the order of the labels that keeps the order of the projects.
     *
     * @param candidates the projects, not {@code null}
     * @return the label comparator, never {@code null}
     */
    static Comparator<String> order(List<BindingCandidate> candidates)
    {
        Map<String, Integer> positions = new HashMap<>();
        candidates.forEach(candidate -> positions.put(label(candidate), positions.size()));
        return Comparator.comparing(label -> positions.getOrDefault(label, Integer.MAX_VALUE));
    }
}
