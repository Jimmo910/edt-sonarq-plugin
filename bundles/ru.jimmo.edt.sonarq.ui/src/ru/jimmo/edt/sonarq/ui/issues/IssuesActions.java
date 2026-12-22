/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import ru.jimmo.edt.sonarq.core.merge.MergedIssue;

/**
 * What the user asks the host of the view to do. Called on the UI thread; long work belongs to the background.
 * Changes of the tab, the search, the grouping and the severities stay inside the view.
 */
public interface IssuesActions
{
    /** Loads the issues from the server. */
    void refresh();

    /** Stops the running refresh. */
    void cancel();

    /** Opens the settings of the plugin. */
    void openSettings();

    /** Opens the setup of the server and its token. */
    void connect();

    /** Switches to the live analysis without a server. */
    void workWithoutServer();

    /** Switches the live analysis on in the settings. */
    void enableLive();

    /** Checks the whole project on this computer; only for the work without a server. */
    void checkProject();

    /** Hides {@link ViewInput#notice()}. */
    void hideNotice();

    /**
     * Shows another workspace project.
     *
     * @param projectId the {@link ProjectOption#id()}, not {@code null}
     */
    void chooseProject(String projectId);

    /**
     * Shows another branch or merge request.
     *
     * @param scopeId the {@link ScopeOption#id()}, not {@code null}
     */
    void chooseScope(String scopeId);

    /** Binds the workspace project to the server project the plugin proposed. */
    void confirmProposedProject();

    /** Lets the user choose the server project. */
    void chooseServerProject();

    /**
     * Opens the module at the line of an issue.
     *
     * @param issue an issue with a path, not {@code null}
     */
    void openIssue(MergedIssue issue);

    /**
     * Suppresses an issue with a comment in the module.
     *
     * @param issue an issue with a line, not {@code null}
     */
    void suppress(MergedIssue issue);

    /**
     * Opens the full description of a rule.
     *
     * @param ruleKey the key of the rule as the server or the engine reported it, not {@code null}
     */
    void openRule(String ruleKey);

    /**
     * Tries again what failed.
     *
     * @param failure what failed, not {@code null}
     */
    void retry(Failure failure);

    /**
     * Shows the technical details of a failure.
     *
     * @param failure what failed, not {@code null}
     */
    void showDetails(Failure failure);

    /**
     * Tells that the user switched to the whole project, for a host that loads it on demand.
     */
    default void wholeProjectShown()
    {
    }

    /** What can fail. */
    enum Failure
    {
        /** A request to the server. */
        SERVER,
        /** The live analysis. */
        LIVE
    }
}
