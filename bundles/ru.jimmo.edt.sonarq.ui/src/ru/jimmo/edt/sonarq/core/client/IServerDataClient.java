/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.client;

import java.util.List;
import java.util.Optional;

import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.AnalysisStamp;
import ru.jimmo.edt.sonarq.core.model.BranchInfo;
import ru.jimmo.edt.sonarq.core.model.IssueSearch;
import ru.jimmo.edt.sonarq.core.model.IssueSearchPage;
import ru.jimmo.edt.sonarq.core.model.MergeRequestInfo;
import ru.jimmo.edt.sonarq.core.model.ProfileInfo;
import ru.jimmo.edt.sonarq.core.model.RulesPage;

/**
 * The SonarQube Web API operations that load the data of one project.
 *
 * <p>Unlike {@link ISonarServerClient}, no method turns a refusal of the server into an empty answer.
 */
public interface IServerDataClient
{
    /** The largest page the server gives. */
    int PAGE_SIZE = 500;

    /** The server gives no more results than this for one query. */
    int MAX_RESULTS = 10_000;

    /**
     * @return the edition in lower case, empty when the server does not name it, never {@code null}
     * @throws SonarServerException if the call fails
     */
    String edition() throws SonarServerException;

    /**
     * @param projectKey the project key, not {@code null}
     * @return the analysed branches, never {@code null}
     * @throws SonarServerException if the call fails
     */
    List<BranchInfo> branches(String projectKey) throws SonarServerException;

    /**
     * @param projectKey the project key, not {@code null}
     * @return the analysed merge requests, never {@code null}
     * @throws SonarServerException if the call fails; an edition without branches answers with
     *     {@link FailureKind#NOT_FOUND}
     */
    List<MergeRequestInfo> mergeRequests(String projectKey) throws SonarServerException;

    /**
     * Identifies the last analysis.
     *
     * @param scope the branch or the merge request, not {@code null}
     * @return the stamp, {@link AnalysisStamp#UNKNOWN} when there was no analysis, never {@code null}
     * @throws SonarServerException if the call fails or there is no such merge request
     */
    AnalysisStamp lastAnalysis(AnalysedScope scope) throws SonarServerException;

    /**
     * Searches unresolved issues in a stable order.
     *
     * @param search the query, not {@code null}
     * @param page the 1-based number of a page of {@link #PAGE_SIZE} issues
     * @return the page, never {@code null}
     * @throws SonarServerException if the call fails
     */
    IssueSearchPage issues(IssueSearch search, int page) throws SonarServerException;

    /**
     * Lists the security hotspots to review as issues.
     *
     * @param scope the branch or the merge request, not {@code null}
     * @param page the 1-based number of a page of {@link #PAGE_SIZE} hotspots
     * @return the page, never {@code null}
     * @throws SonarServerException if the call fails
     */
    IssueSearchPage hotspots(AnalysedScope scope, int page) throws SonarServerException;

    /**
     * Returns the text of a file as it was analysed last.
     *
     * @param scope the branch or the merge request, not {@code null}
     * @param path the path of the file in the SonarQube project, not {@code null}
     * @return the text, never {@code null}
     * @throws SonarServerException if the call fails, {@link FailureKind#NOT_FOUND} when there is no such file
     */
    String source(AnalysedScope scope, String path) throws SonarServerException;

    /**
     * @param scope the branch or the merge request, not {@code null}
     * @return whether the server has it
     * @throws SonarServerException if the call fails
     */
    boolean exists(AnalysedScope scope) throws SonarServerException;

    /**
     * @param projectKey the project key, not {@code null}
     * @return the quality profile the project uses for BSL, empty when there is none
     * @throws SonarServerException if the call fails
     */
    Optional<ProfileInfo> bslProfile(String projectKey) throws SonarServerException;

    /**
     * @param profileKey the key of the quality profile, not {@code null}
     * @param page the 1-based number of a page of {@link #PAGE_SIZE} rules
     * @return the page of active rules, never {@code null}
     * @throws SonarServerException if the call fails
     */
    RulesPage activeRules(String profileKey, int page) throws SonarServerException;
}
