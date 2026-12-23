/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

import ru.jimmo.edt.sonarq.core.scope.GitHead;
import ru.jimmo.edt.sonarq.core.state.ServerIssues;

/**
 * A finished check of the whole project as it is kept on the disk.
 *
 * @param conditions what else the result depends on, not {@code null}
 * @param head what was checked out, or {@code null} when it was not known
 * @param startedAt when the analyzer started, not {@code null}
 * @param modules the modules the check covers, not {@code null}
 * @param kept the paths of those whose text differed from git, not {@code null}
 * @param issues the found issues, not {@code null}
 */
record StoredCheck(CheckConditions conditions, GitHead head, Instant startedAt,
    List<ModuleStamps.StoredModule> modules, List<String> kept, ServerIssues issues)
{
    StoredCheck
    {
        Objects.requireNonNull(conditions);
        Objects.requireNonNull(startedAt);
        Objects.requireNonNull(issues);
        modules = List.copyOf(modules);
        kept = List.copyOf(kept);
    }
}
