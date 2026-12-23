/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.eclipse.core.runtime.IProgressMonitor;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.scope.GitHead;
import ru.jimmo.edt.sonarq.core.state.Completeness;
import ru.jimmo.edt.sonarq.core.state.ServerIssues;

/**
 * What is left of a check of an earlier session after the project was compared with what the check saw.
 *
 * @param texts the texts of the modules it still covers, not {@code null}
 * @param issues the issues in these modules, not {@code null}
 * @param otherCheckout whether something else is checked out now, or it is not known whether it is
 */
record RestoredCheck(CheckedTexts texts, ServerIssues issues, boolean otherCheckout)
{
    /**
     * Reads the last check of a project. Slow.
     *
     * @param host the project, not {@code null}
     * @param open the paths of the modules open in editors, not {@code null}
     * @param monitor cancels the work, not {@code null}
     * @return the check, empty when there is none that is of use
     * @throws IOException if the project cannot be read
     */
    static Optional<RestoredCheck> read(SessionHost host, Set<String> open, IProgressMonitor monitor)
        throws IOException
    {
        Optional<StoredCheck> found = host.checks().read(host.name(), host.folder(), host.checkConditions());
        if (found.isEmpty())
        {
            return Optional.empty();
        }
        StoredCheck stored = found.get();
        GitHead head = GitHead.read(host.folder()).orElse(null);
        Set<String> withIssues = new HashSet<>();
        stored.issues().issues().forEach(issue -> withIssues.add(pathOf(issue, host.name())));
        CheckedTexts texts = CheckedTexts.restore(host, stored, withIssues, open, monitor);
        boolean sameCheckout = stored.head() != null && head != null && head.isSameCheckout(stored.head());
        return Optional.of(new RestoredCheck(texts, covered(stored.issues(), texts, host.name()), !sameCheckout));
    }

    /** Leaves out the issues of files that are gone or have an unknown text. Those of the project itself stay. */
    private static ServerIssues covered(ServerIssues all, CheckedTexts texts, String project)
    {
        List<SonarIssue> issues = all.issues().stream().filter(issue ->
        {
            String path = pathOf(issue, project);
            return path.isEmpty() || texts.knows(path);
        }).toList();
        int total = all.completeness() == Completeness.TRUNCATED ? all.serverTotal() : issues.size();
        return new ServerIssues(all.source(), texts.analysisId(), null, issues, all.completeness(), all.hotspots(),
            all.carriedOver(), total, all.loadedAt());
    }

    /**
     * @param issue an issue of a check, not {@code null}
     * @param project the name of the project, not {@code null}
     * @return the project-relative path of its file, empty when it has none, never {@code null}
     */
    static String pathOf(SonarIssue issue, String project)
    {
        String component = issue.componentKey();
        return component.startsWith(project + ':') ? component.substring(project.length() + 1)
            : component.equals(project) ? "" : component; //$NON-NLS-1$
    }
}
