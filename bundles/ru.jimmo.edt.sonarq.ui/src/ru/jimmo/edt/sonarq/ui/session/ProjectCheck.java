/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.Objects;

import ru.jimmo.edt.sonarq.core.model.IssueSnapshot;

/**
 * What a check of the whole project on this computer gave.
 *
 * @param found the found issues, not {@code null}
 * @param limited whether the settings of the project limit the check to some subsystems or to the changes since a
 *     branch, so that its silence proves nothing for the rest
 * @param conditions what the result depends on besides the modules, {@code null} when it is not known for sure
 */
public record ProjectCheck(IssueSnapshot found, boolean limited, CheckConditions conditions)
{
    /** Requires the issues. */
    public ProjectCheck
    {
        Objects.requireNonNull(found);
    }
}
