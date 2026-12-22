/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import ru.jimmo.edt.sonarq.core.merge.IssueOrigin;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.serverdata.ServerScope;
import ru.jimmo.edt.sonarq.ui.session.BindingState;
import ru.jimmo.edt.sonarq.ui.session.SessionState;

/** The addresses of issues on the server. */
final class IssueLinks
{
    private IssueLinks()
    {
    }

    /**
     * @param state the state of the session, not {@code null}
     * @param issue the issue, not {@code null}
     * @return the address of its page, empty for a live issue and without a server, never {@code null}
     */
    static Optional<String> page(SessionState state, MergedIssue issue)
    {
        if (state.binding().kind() != BindingState.Kind.BOUND || state.serverUrl() == null
            || issue.origin() != IssueOrigin.SERVER)
        {
            return Optional.empty();
        }
        boolean hotspot = issue.issue().type() == SonarIssueType.SECURITY_HOTSPOT;
        ServerScope scope = state.scope().scope();
        boolean request = issue.inMergeRequest() && scope != null && scope.mergeRequest() != null;
        StringBuilder page = new StringBuilder(state.serverUrl());
        page.append(hotspot ? "/security_hotspots?id=" : "/project/issues?id=") //$NON-NLS-1$ //$NON-NLS-2$
            .append(encode(state.binding().binding().projectKey()));
        if (request)
        {
            page.append("&pullRequest=").append(encode(scope.mergeRequest().key())); //$NON-NLS-1$
        }
        else if (scope != null && scope.branchesSupported() && !scope.branch().isEmpty())
        {
            page.append("&branch=").append(encode(scope.branch())); //$NON-NLS-1$
        }
        String key = request ? issue.mergeRequestKey() : issue.id().value();
        return Optional.of(page.append(hotspot ? "&hotspots=" : "&open=") //$NON-NLS-1$ //$NON-NLS-2$
            .append(encode(key)).toString());
    }

    private static String encode(String value)
    {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
