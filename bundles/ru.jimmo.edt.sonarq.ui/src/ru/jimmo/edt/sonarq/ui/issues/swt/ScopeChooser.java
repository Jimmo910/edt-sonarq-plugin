/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.dialogs.ElementListSelectionDialog;
import org.eclipse.ui.dialogs.FilteredList;

import ru.jimmo.edt.sonarq.ui.issues.IssuesMessages;
import ru.jimmo.edt.sonarq.ui.issues.ScopeOption;

/** Lets the user choose one of many branches and merge requests with a filter, in the given order. */
final class ScopeChooser extends ElementListSelectionDialog
{
    private final Comparator<String> order;

    /**
     * @param parent the parent, not {@code null}
     * @param scopes the alternatives, not {@code null}
     * @param current the one that is shown now, or {@code null}
     */
    ScopeChooser(Shell parent, List<ScopeOption> scopes, ScopeOption current)
    {
        super(parent, new LabelProvider()
        {
            @Override
            public String getText(Object element)
            {
                return ((ScopeOption)element).label();
            }
        });
        order = order(scopes);
        setTitle(IssuesMessages.Scope_Choose);
        setMessage(IssuesMessages.Scope_Choose_Text);
        setMultipleSelection(false);
        setElements(scopes.toArray());
        if (current != null)
        {
            setInitialSelections(current);
        }
    }

    /**
     * Opens the dialog.
     *
     * @return the chosen one, or {@code null} when the dialog was cancelled
     */
    ScopeOption choose()
    {
        return open() == OK ? (ScopeOption)getFirstResult() : null;
    }

    /** Without this the list sorts the labels alphabetically and compares only their beginnings with the filter. */
    @Override
    protected FilteredList createFilteredList(Composite parent)
    {
        FilteredList list = super.createFilteredList(parent);
        list.setComparator(order);
        list.setFilterMatcher(new Words());
        return list;
    }

    /**
     * @param scopes the alternatives, not {@code null}
     * @return compares their labels so that the order stays, never {@code null}
     */
    static Comparator<String> order(List<ScopeOption> scopes)
    {
        Map<String, Integer> positions = new HashMap<>();
        scopes.forEach(scope -> positions.putIfAbsent(scope.label(), positions.size()));
        return Comparator.comparing(label -> positions.getOrDefault(label, Integer.MAX_VALUE));
    }

    /** Every typed word has to be found somewhere in the label. */
    static final class Words implements FilteredList.FilterMatcher
    {
        private String[] words = {};

        @Override
        public void setFilter(String pattern, boolean ignoreCase, boolean ignoreWildCards)
        {
            words = pattern.strip().toLowerCase(Locale.ROOT).split("\\s+"); //$NON-NLS-1$
        }

        @Override
        public boolean match(Object element)
        {
            String label = ((ScopeOption)element).label().toLowerCase(Locale.ROOT);
            return List.of(words).stream().allMatch(label::contains);
        }
    }
}
