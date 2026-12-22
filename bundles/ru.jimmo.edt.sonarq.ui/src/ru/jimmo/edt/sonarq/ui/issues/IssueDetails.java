/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.List;

/**
 * The selected issue in detail.
 *
 * @param title the message, not {@code null}
 * @param module the name of the module, not {@code null}
 * @param facts the severity, the place and the origin in words, not {@code null}
 * @param description the description of the rule, not {@code null}
 * @param openLabel the text of the button that opens the code, not {@code null}
 * @param canOpen whether there is a file to open
 * @param canSuppress whether a suppression comment can be placed
 */
public record IssueDetails(String title, String module, String facts, List<TextBlock> description,
    String openLabel, boolean canOpen, boolean canSuppress)
{
}
