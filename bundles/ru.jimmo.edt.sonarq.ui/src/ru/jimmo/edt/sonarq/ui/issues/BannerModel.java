/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.List;

/**
 * A message above the list.
 *
 * @param title what happened, one short sentence, not {@code null}
 * @param text what it means for the user, not {@code null}
 * @param actions what he can do, not {@code null}
 */
public record BannerModel(String title, String text, List<ViewAction> actions)
{
}
