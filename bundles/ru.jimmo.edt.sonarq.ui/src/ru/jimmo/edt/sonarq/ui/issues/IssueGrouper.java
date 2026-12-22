/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.merge.Novelty;
import ru.jimmo.edt.sonarq.core.state.IssueProjection;

/** Filters the issues of a tab and puts them into groups. */
final class IssueGrouper
{
    /** A longer list opens with collapsed groups, so that the user sees the modules first. */
    static final int AUTO_EXPAND_LIMIT = 500;

    private static final String EMPTY = ""; //$NON-NLS-1$

    private final IssueFormatter formatter;

    /**
     * @param formatter writes the names of modules and rules, not {@code null}
     */
    IssueGrouper(IssueFormatter formatter)
    {
        this.formatter = formatter;
    }

    /**
     * Among the changes of the user the new issues come first, and so do the modules that have some.
     *
     * @param projection the issues of the tab, not {@code null}
     * @param choices the tab, the filter and the grouping, not {@code null}
     * @return the rows, never {@code null}
     */
    IssueList group(IssueProjection projection, ViewChoices choices)
    {
        String[] words = choices.search().isBlank() ? new String[0]
            : choices.search().strip().toLowerCase(Locale.ROOT).split("\\s+"); //$NON-NLS-1$
        // The title of the only module would repeat the name of the tab.
        boolean oneModule = choices.tab() == IssuesTab.OPEN_MODULE && choices.grouping() == Grouping.MODULE;
        boolean flat = oneModule || choices.grouping() == Grouping.NONE;
        Groups groups = switch (choices.grouping())
        {
            case MODULE -> oneModule ? new OneModule() : new ByModule();
            case RULE -> new ByRule();
            case SEVERITY -> new BySeverity();
            case NONE -> new Flat(choices.tab() == IssuesTab.MY_CHANGES);
        };
        Predicate<MergedIssue> matching = issue -> !choices.hidden()
            .contains(SeverityGroup.of(issue.issue().severity())) && (words.length == 0 || matches(issue, words));
        int shown = 0;
        if (choices.tab() == IssuesTab.MY_CHANGES)
        {
            Predicate<MergedIssue> isNew = issue -> issue.novelty() == Novelty.NEW;
            shown += add(projection, isNew.and(matching), groups);
            shown += add(projection, isNew.negate().and(matching), groups);
        }
        else
        {
            shown += add(projection, matching, groups);
        }
        List<Draft> drafts = groups.sorted();
        boolean expandAll = shown <= AUTO_EXPAND_LIMIT || drafts.size() == 1;
        return new IssueList(choices.grouping(), flat, drafts.stream().map(draft -> new IssueGroup(draft.key,
            draft.title, draft.detail, draft.tooltip, List.copyOf(draft.issues),
            flat || choices.expansion().getOrDefault(draft.key, Boolean.valueOf(expandAll)).booleanValue())).toList(),
            shown);
    }

    /** Adds the wanted issues in the order of the projection and counts them. */
    private static int add(IssueProjection projection, Predicate<MergedIssue> wanted, Groups groups)
    {
        int added = 0;
        for (FileIssues file : projection.files())
        {
            added += add(file.issues(), wanted, groups);
        }
        return added + add(projection.withoutFile(), wanted, groups);
    }

    private static int add(List<MergedIssue> issues, Predicate<MergedIssue> wanted, Groups groups)
    {
        int added = 0;
        for (MergedIssue issue : issues)
        {
            if (wanted.test(issue))
            {
                groups.draft(issue).issues.add(issue);
                added++;
            }
        }
        return added;
    }

    /** Every word has to be found in the message, in the module or in the rule. */
    private boolean matches(MergedIssue issue, String[] words)
    {
        String text = String.join("\n", issue.issue().message(), formatter.moduleName(issue), //$NON-NLS-1$
            RuleTexts.shortKey(issue.issue().ruleKey())).toLowerCase(Locale.ROOT);
        for (String word : words)
        {
            if (!text.contains(word))
            {
                return false;
            }
        }
        return true;
    }

    /** A group while it is being filled. */
    private static final class Draft
    {
        private final String key;

        private final String title;

        private final String detail;

        private final String tooltip;

        private final List<MergedIssue> issues = new ArrayList<>();

        Draft(String key, String title, String tooltip)
        {
            this(key, title, EMPTY, tooltip);
        }

        Draft(String key, String title, String detail, String tooltip)
        {
            this.key = key;
            this.title = title;
            this.detail = detail;
            this.tooltip = tooltip;
        }
    }

    /** One way of grouping. */
    private interface Groups
    {
        /** Finds or creates the group of an issue. */
        Draft draft(MergedIssue issue);

        /** Gives the groups in the order of the list. */
        List<Draft> sorted();
    }

    /** The issues of one module in the order of its lines. */
    private static final class OneModule implements Groups
    {
        private final Draft all = new Draft("all", IssuesMessages.Group_Flat, EMPTY); //$NON-NLS-1$

        @Override
        public Draft draft(MergedIssue issue)
        {
            return all;
        }

        @Override
        public List<Draft> sorted()
        {
            return all.issues.isEmpty() ? List.of() : List.of(all);
        }
    }

    /** Keeps the order the issues come in: by path, issues without a file last. */
    private final class ByModule implements Groups
    {
        private final Map<String, Draft> drafts = new HashMap<>();

        private final List<Draft> order = new ArrayList<>();

        @Override
        public Draft draft(MergedIssue issue)
        {
            return drafts.computeIfAbsent(key(issue), key ->
            {
                Draft draft = create(key, issue);
                order.add(draft);
                return draft;
            });
        }

        private static String key(MergedIssue issue)
        {
            return "module:" + (issue.path() != null ? issue.path() : "*" + issue.place()); //$NON-NLS-1$ //$NON-NLS-2$
        }

        private Draft create(String key, MergedIssue issue)
        {
            if (issue.path() != null)
            {
                return new Draft(key, formatter.moduleName(issue.path()), issue.path());
            }
            return issue.place() == IssuePlace.PROJECT
                ? new Draft(key, IssuesMessages.Group_Project, IssuesMessages.Hint_Line_Project)
                : new Draft(key, IssuesMessages.Group_Outside, IssuesMessages.Hint_Line_Outside);
        }

        @Override
        public List<Draft> sorted()
        {
            return order;
        }
    }

    /** The most frequent rule first. */
    private final class ByRule implements Groups
    {
        private final Map<String, Draft> drafts = new HashMap<>();

        @Override
        public Draft draft(MergedIssue issue)
        {
            String rule = issue.issue().ruleKey();
            return drafts.computeIfAbsent(rule, this::create);
        }

        private Draft create(String rule)
        {
            String name = formatter.ruleName(rule);
            String shortKey = RuleTexts.shortKey(rule);
            return new Draft("rule:" + rule, name, name.equals(shortKey) ? EMPTY : shortKey, rule); //$NON-NLS-1$
        }

        @Override
        public List<Draft> sorted()
        {
            return drafts.values().stream().sorted(Comparator.comparingInt((Draft draft) -> -draft.issues.size())
                .thenComparing(draft -> draft.title).thenComparing(draft -> draft.key)).toList();
        }
    }

    /** The most severe first. */
    private static class BySeverity implements Groups
    {
        private final Map<SeverityGroup, Draft> drafts = new EnumMap<>(SeverityGroup.class);

        @Override
        public Draft draft(MergedIssue issue)
        {
            return drafts.computeIfAbsent(SeverityGroup.of(issue.issue().severity()),
                severity -> new Draft("severity:" + severity, severity.title(), severity.title())); //$NON-NLS-1$
        }

        @Override
        public List<Draft> sorted()
        {
            return List.copyOf(drafts.values());
        }
    }

    /** One list, ordered as {@link BySeverity} orders its groups, on request with all new issues before the others. */
    private static final class Flat extends BySeverity
    {
        private final boolean newFirst;

        Flat(boolean newFirst)
        {
            this.newFirst = newFirst;
        }

        @Override
        public List<Draft> sorted()
        {
            Draft all = new Draft("all", IssuesMessages.Group_Flat, EMPTY); //$NON-NLS-1$
            super.sorted().forEach(draft -> all.issues.addAll(draft.issues));
            if (newFirst)
            {
                // The sort is stable, so the severities keep their order.
                all.issues.sort(Comparator.comparing(issue -> issue.novelty() != Novelty.NEW));
            }
            return all.issues.isEmpty() ? List.of() : List.of(all);
        }
    }
}
