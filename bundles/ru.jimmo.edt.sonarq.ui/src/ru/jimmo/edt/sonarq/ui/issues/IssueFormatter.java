/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ru.jimmo.edt.sonarq.core.localanalysis.DiagnosticsCatalog;
import ru.jimmo.edt.sonarq.core.merge.IssueOrigin;
import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.merge.Novelty;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/** Writes one issue in words. Not thread-safe. */
final class IssueFormatter
{
    private static final String EMPTY = ""; //$NON-NLS-1$

    private static final String SPACE = " "; //$NON-NLS-1$

    private final RuleTexts rules;

    private final ModuleNames moduleNames = new ModuleNames();

    private final Map<String, String> namesByPath = new HashMap<>();

    /**
     * @param rules the rule catalogue, not {@code null}
     */
    IssueFormatter(RuleTexts rules)
    {
        this.rules = rules;
    }

    String moduleName(String path)
    {
        return namesByPath.computeIfAbsent(path, moduleNames::of);
    }

    /** The name of the module, or what the issue without a file is about. */
    String moduleName(MergedIssue issue)
    {
        if (issue.path() != null)
        {
            return moduleName(issue.path());
        }
        return issue.place() == IssuePlace.PROJECT ? IssuesMessages.Group_Project
            : moduleName(componentPath(issue));
    }

    /** The full path, empty for an issue of the project itself. */
    static String path(MergedIssue issue)
    {
        if (issue.path() != null)
        {
            return issue.path();
        }
        return issue.place() == IssuePlace.PROJECT ? EMPTY : componentPath(issue);
    }

    private static String componentPath(MergedIssue issue)
    {
        String component = issue.issue().componentKey();
        return component.substring(component.lastIndexOf(':') + 1);
    }

    /** The name of a rule, its short key when the catalogue does not know it. */
    String ruleName(String ruleKey)
    {
        String key = RuleTexts.shortKey(ruleKey);
        return rules.find(key).map(DiagnosticsCatalog.Entry::name).filter(name -> !name.isBlank()).orElse(key);
    }

    /**
     * @param issue the issue, not {@code null}
     * @param source where the full list comes from, not {@code null}
     * @return the texts of its row, never {@code null}
     */
    RowTexts row(MergedIssue issue, ListSource source)
    {
        String ruleKey = issue.issue().ruleKey();
        String name = ruleName(ruleKey);
        OriginKind origin = origin(issue, source);
        return new RowTexts(SeverityGroup.of(issue.issue().severity()), severityName(issue.issue().severity()),
            oneLine(issue.issue().message()), moduleName(issue), path(issue), origin, originName(origin),
            originHint(origin, source), line(issue), lineHint(issue), RuleTexts.shortKey(ruleKey),
            name.equals(RuleTexts.shortKey(ruleKey)) ? ruleKey : name + '\n' + ruleKey);
    }

    IssueDetails details(MergedIssue issue, ListSource source)
    {
        String key = RuleTexts.shortKey(issue.issue().ruleKey());
        Optional<DiagnosticsCatalog.Entry> rule = rules.find(key);
        List<TextBlock> description =
            rule.map(entry -> RuleDescription.parse(entry.description(), entry.name())).orElse(List.of());
        if (description.isEmpty())
        {
            description =
                List.of(new TextBlock(TextBlock.Kind.PARAGRAPH, IssuesMessages.Details_NoDescription));
        }
        boolean hasLine = issue.issue().line() > 0;
        return new IssueDetails(oneLine(issue.issue().message()), moduleName(issue), facts(issue, source),
            description, hasLine ? IssuesMessages.Action_OpenLine : IssuesMessages.Action_OpenFile,
            issue.path() != null, canSuppress(issue));
    }

    /** A suppression comment needs a line in a file of the project. */
    static boolean canSuppress(MergedIssue issue)
    {
        return issue.path() != null && issue.issue().line() > 0
            && (issue.place() == IssuePlace.LINE || issue.place() == IssuePlace.REPORTED);
    }

    String copyText(MergedIssue issue, ListSource source)
    {
        String path = path(issue);
        String place = issue.issue().line() > 0 ? line(issue) : placeInWords(issue);
        String where = path.isEmpty() ? moduleName(issue)
            : IssuesMessages.format(IssuesMessages.Copy_Line, moduleName(issue), place, path);
        return String.join(System.lineSeparator(),
            IssuesMessages.format(IssuesMessages.Copy_Title, severityName(issue.issue().severity()),
                issue.issue().message()),
            where, IssuesMessages.format(IssuesMessages.Copy_Rule, RuleTexts.shortKey(issue.issue().ruleKey()),
                originName(origin(issue, source))));
    }

    static OriginKind origin(MergedIssue issue, ListSource source)
    {
        if (issue.stale())
        {
            return OriginKind.STALE;
        }
        if (issue.origin() == IssueOrigin.SERVER)
        {
            return source == ListSource.CHECK ? OriginKind.CHECK : OriginKind.SERVER;
        }
        return isUnverified(issue, source) ? OriginKind.UNVERIFIED : OriginKind.LIVE;
    }

    /** Without a server there is nothing to verify a live issue with. */
    private static boolean isUnverified(MergedIssue issue, ListSource source)
    {
        return issue.novelty() == Novelty.UNVERIFIED && (source == ListSource.SERVER || source == ListSource.NONE);
    }

    private static String originName(OriginKind origin)
    {
        return switch (origin)
        {
            case SERVER -> IssuesMessages.Origin_Server;
            case CHECK -> IssuesMessages.Origin_Check;
            case LIVE -> IssuesMessages.Origin_Live;
            case UNVERIFIED -> IssuesMessages.Origin_Unverified;
            case STALE -> IssuesMessages.Origin_Stale;
        };
    }

    private static String originHint(OriginKind origin, ListSource source)
    {
        return switch (origin)
        {
            case SERVER -> IssuesMessages.Hint_Origin_Server;
            case CHECK -> IssuesMessages.Hint_Origin_Check;
            case LIVE -> source == ListSource.SERVER ? IssuesMessages.Hint_Origin_Live
                : IssuesMessages.Hint_Origin_LiveStandalone;
            case UNVERIFIED -> IssuesMessages.Hint_Origin_Unverified;
            case STALE -> IssuesMessages.Hint_Origin_Stale;
        };
    }

    private static String line(MergedIssue issue)
    {
        return issue.issue().line() > 0 && issue.place() != IssuePlace.UNKNOWN
            ? IssuesMessages.format(IssuesMessages.Line_Number, issue.issue().line()) : IssuesMessages.Line_None;
    }

    private static String lineHint(MergedIssue issue)
    {
        return switch (issue.place())
        {
            case LINE -> EMPTY;
            case REPORTED -> IssuesMessages.Hint_Line_Reported;
            case FILE -> IssuesMessages.Hint_Line_File;
            case PROJECT -> IssuesMessages.Hint_Line_Project;
            case OUTSIDE -> IssuesMessages.Hint_Line_Outside;
            case UNKNOWN -> issue.analysedLine() > 0
                ? IssuesMessages.format(IssuesMessages.Hint_Line_UnknownWas, issue.analysedLine())
                : IssuesMessages.Hint_Line_Unknown;
        };
    }

    private static String placeInWords(MergedIssue issue)
    {
        return switch (issue.place())
        {
            case LINE, REPORTED -> IssuesMessages.format(IssuesMessages.Fact_Line, issue.issue().line());
            case FILE -> IssuesMessages.Fact_NoLine_File;
            case PROJECT -> IssuesMessages.Fact_NoLine_Project;
            case OUTSIDE -> IssuesMessages.Fact_NoLine_Outside;
            case UNKNOWN -> IssuesMessages.Fact_NoLine_Unknown;
        };
    }

    private static String facts(MergedIssue issue, ListSource source)
    {
        List<String> sentences = new ArrayList<>();
        sentences.add(String.join(", ", severityName(issue.issue().severity()), placeInWords(issue), //$NON-NLS-1$
            foundBy(issue, source)));
        if (issue.issue().type() == SonarIssueType.SECURITY_HOTSPOT)
        {
            sentences.add(IssuesMessages.Fact_Hotspot);
        }
        if (issue.stale())
        {
            sentences.add(IssuesMessages.Fact_Stale);
        }
        if (issue.inMergeRequest())
        {
            sentences.add(IssuesMessages.Fact_InMergeRequest);
        }
        if (issue.place() == IssuePlace.REPORTED || issue.place() == IssuePlace.UNKNOWN)
        {
            sentences.add(lineHint(issue) + '.');
        }
        return String.join(SPACE, sentences);
    }

    private static String foundBy(MergedIssue issue, ListSource source)
    {
        if (issue.origin() == IssueOrigin.SERVER)
        {
            return source == ListSource.CHECK ? IssuesMessages.Fact_Check : IssuesMessages.Fact_Server;
        }
        if (isUnverified(issue, source))
        {
            return IssuesMessages.Fact_Unverified;
        }
        return source == ListSource.SERVER ? IssuesMessages.Fact_Live : IssuesMessages.Fact_LiveStandalone;
    }

    private static String severityName(SonarSeverity severity)
    {
        return switch (severity)
        {
            case BLOCKER -> IssuesMessages.Severity_One_Blocker;
            case CRITICAL -> IssuesMessages.Severity_One_Critical;
            case MAJOR -> IssuesMessages.Severity_One_Major;
            case MINOR -> IssuesMessages.Severity_One_Minor;
            case INFO -> IssuesMessages.Severity_One_Info;
        };
    }

    private static String oneLine(String message)
    {
        return message.indexOf('\n') < 0 && message.indexOf('\r') < 0 ? message
            : message.strip().replaceAll("\\s*\\R\\s*", SPACE); //$NON-NLS-1$
    }
}
