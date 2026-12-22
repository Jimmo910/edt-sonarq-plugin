/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.client;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.AnalysisStamp;
import ru.jimmo.edt.sonarq.core.model.BranchInfo;
import ru.jimmo.edt.sonarq.core.model.IssueFacet;
import ru.jimmo.edt.sonarq.core.model.IssueSearch;
import ru.jimmo.edt.sonarq.core.model.IssueSearchPage;
import ru.jimmo.edt.sonarq.core.model.MergeRequestInfo;
import ru.jimmo.edt.sonarq.core.model.ProfileInfo;
import ru.jimmo.edt.sonarq.core.model.RulesPage;

/** {@link IServerDataClient} on top of {@link SonarHttpClient}. Safe for concurrent use. */
public final class SonarDataClient implements IServerDataClient
{
    private static final Pattern MAJOR_MINOR = Pattern.compile("(\\d+)\\.(\\d+).*"); //$NON-NLS-1$

    private static final String PAGE = "&ps=" + PAGE_SIZE + "&p="; //$NON-NLS-1$ //$NON-NLS-2$

    private final SonarHttpClient http;

    /** Whether the server knows the parameter names of version 10.2; {@code null} until it is asked. */
    private volatile Boolean renamedParameters;

    /**
     * @param http the client that sends the requests, not {@code null}
     */
    public SonarDataClient(SonarHttpClient http)
    {
        this.http = http;
    }

    @Override
    public String edition() throws SonarServerException
    {
        return http.getJson("/api/navigation/global", SonarJsonParser::parseEdition); //$NON-NLS-1$
    }

    @Override
    public List<BranchInfo> branches(String projectKey) throws SonarServerException
    {
        return http.getJson("/api/project_branches/list?project=" + encode(projectKey), //$NON-NLS-1$
            SonarJsonParser::parseBranches);
    }

    @Override
    public List<MergeRequestInfo> mergeRequests(String projectKey) throws SonarServerException
    {
        return http.getJson("/api/project_pull_requests/list?project=" + encode(projectKey), //$NON-NLS-1$
            ServerDataParser::parseMergeRequests);
    }

    @Override
    public AnalysisStamp lastAnalysis(AnalysedScope scope) throws SonarServerException
    {
        if (!scope.isMergeRequest())
        {
            return http.getJson("/api/project_analyses/search?ps=1&project=" + encode(scope.projectKey()) //$NON-NLS-1$
                + scopeParameters(scope), ServerDataParser::parseLastAnalysis);
        }
        // The list of analyses ignores the merge request and answers with the main branch.
        return mergeRequests(scope.projectKey()).stream()
            .filter(request -> request.key().equals(scope.mergeRequest())).findFirst()
            .map(request -> new AnalysisStamp("", request.analysisDate(), null)) //$NON-NLS-1$
            .orElseThrow(() -> new SonarServerException(404, "No such merge request on the server")); //$NON-NLS-1$
    }

    @Override
    public IssueSearchPage issues(IssueSearch search, int page) throws SonarServerException
    {
        AnalysedScope scope = search.scope();
        String component = hasRenamedParameters() ? "&components=" : "&componentKeys="; //$NON-NLS-1$ //$NON-NLS-2$
        StringBuilder url = new StringBuilder("/api/issues/search?resolved=false&s=FILE_LINE&asc=true") //$NON-NLS-1$
            .append(PAGE).append(page)
            .append(component).append(encode(scope.projectKey()))
            .append(scopeParameters(scope));
        for (Map.Entry<IssueFacet, String> filter : search.filters().entrySet())
        {
            url.append('&').append(filter.getKey().parameter()).append('=').append(encode(filter.getValue()));
        }
        if (search.facet() != null)
        {
            url.append("&facets=").append(search.facet().parameter()); //$NON-NLS-1$
        }
        return http.getJson(url.toString(), ServerDataParser::parseIssues);
    }

    @Override
    public IssueSearchPage hotspots(AnalysedScope scope, int page) throws SonarServerException
    {
        String project = hasRenamedParameters() ? "&project=" : "&projectKey="; //$NON-NLS-1$ //$NON-NLS-2$
        return http.getJson("/api/hotspots/search?status=TO_REVIEW" + PAGE + page //$NON-NLS-1$
            + project + encode(scope.projectKey()) + scopeParameters(scope), ServerDataParser::parseHotspots);
    }

    @Override
    public String source(AnalysedScope scope, String path) throws SonarServerException
    {
        return http.getText("/api/sources/raw?key=" + encode(scope.projectKey() + ':' + path) //$NON-NLS-1$
            + scopeParameters(scope));
    }

    @Override
    public boolean exists(AnalysedScope scope) throws SonarServerException
    {
        try
        {
            http.getJson("/api/components/show?component=" + encode(scope.projectKey()) //$NON-NLS-1$
                + scopeParameters(scope), ServerDataParser::parseComponentKey);
            return true;
        }
        catch (SonarServerException e)
        {
            if (e.getKind() == FailureKind.NOT_FOUND)
            {
                return false;
            }
            throw e;
        }
    }

    @Override
    public Optional<ProfileInfo> bslProfile(String projectKey) throws SonarServerException
    {
        return http.getJson("/api/qualityprofiles/search?language=bsl&project=" + encode(projectKey), //$NON-NLS-1$
            ServerDataParser::parseProfile);
    }

    @Override
    public RulesPage activeRules(String profileKey, int page) throws SonarServerException
    {
        String fields = "&f=actives,params,severity,name"; //$NON-NLS-1$
        return http.getJson("/api/rules/search?activation=true" + fields + PAGE + page //$NON-NLS-1$
            + "&qprofile=" + encode(profileKey), ServerDataParser::parseRulesPage); //$NON-NLS-1$
    }

    /**
     * Tells whether the server knows "components" and "project" instead of "componentKeys" and "projectKey".
     * An older server ignores an unknown parameter and searches all projects, so there is no error to react to
     * and the version decides.
     */
    private boolean hasRenamedParameters() throws SonarServerException
    {
        Boolean known = renamedParameters;
        if (known == null)
        {
            known = Boolean.valueOf(isAtLeast102(http.serverVersion()));
            renamedParameters = known;
        }
        return known.booleanValue();
    }

    /**
     * @param version the server version, not {@code null}
     * @return whether it is 10.2 or newer, including the versions named by the year
     */
    static boolean isAtLeast102(String version)
    {
        Matcher matcher = MAJOR_MINOR.matcher(version);
        if (!matcher.matches())
        {
            return false;
        }
        int major = Integer.parseInt(matcher.group(1));
        return major > 10 || major == 10 && Integer.parseInt(matcher.group(2)) >= 2;
    }

    private static String scopeParameters(AnalysedScope scope)
    {
        if (scope.isMergeRequest())
        {
            return "&pullRequest=" + encode(scope.mergeRequest()); //$NON-NLS-1$
        }
        return scope.branch() != null ? "&branch=" + encode(scope.branch()) : ""; //$NON-NLS-1$ //$NON-NLS-2$
    }

    private static String encode(String value)
    {
        return SonarHttpClient.encode(value);
    }
}
