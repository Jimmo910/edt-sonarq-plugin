/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

/**
 * An analysed branch or a merge request.
 *
 * @param id the value given back to {@link IssuesActions#chooseScope(String)}, not {@code null}
 * @param mergeRequest the number of the merge request, or {@code null} for a branch
 * @param name the name of the branch or the title of the merge request; {@code null} for the automatic choice
 */
public record ScopeOption(String id, String mergeRequest, String name)
{
    /**
     * @param id the identifier, not {@code null}
     * @return the choice that leaves the branch to the plugin, never {@code null}
     */
    public static ScopeOption automatic(String id)
    {
        return new ScopeOption(id, null, null);
    }

    /**
     * @param id the identifier, not {@code null}
     * @param name the name of the branch, not {@code null}
     * @return the choice, never {@code null}
     */
    public static ScopeOption branch(String id, String name)
    {
        return new ScopeOption(id, null, name);
    }

    /**
     * @param id the identifier, not {@code null}
     * @param number the number of the merge request, not {@code null}
     * @param title its title, not {@code null}
     * @return the choice, never {@code null}
     */
    public static ScopeOption mergeRequest(String id, String number, String title)
    {
        return new ScopeOption(id, number, title);
    }

    /**
     * @return the text for a narrow panel, never {@code null}
     */
    public String shortLabel()
    {
        return mergeRequest != null
            ? IssuesMessages.format(IssuesMessages.Scope_MergeRequestShort, mergeRequest, name)
            : name != null ? name : IssuesMessages.Scope_Automatic;
    }

    /**
     * @return the text for the user, never {@code null}
     */
    public String label()
    {
        if (name == null)
        {
            return IssuesMessages.Scope_Automatic;
        }
        return mergeRequest != null ? IssuesMessages.format(IssuesMessages.Scope_MergeRequest, mergeRequest, name)
            : IssuesMessages.format(IssuesMessages.Scope_Branch, name);
    }
}
