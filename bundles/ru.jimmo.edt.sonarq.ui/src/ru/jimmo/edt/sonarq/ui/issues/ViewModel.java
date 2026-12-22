/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.util.List;

/**
 * What the widgets show.
 *
 * @param header the first line, not {@code null}
 * @param banner the message above the list, or {@code null}
 * @param tabs the tabs, not {@code null}
 * @param chips the severity switches, not {@code null}
 * @param list the rows, not {@code null}
 * @param status the last line, not {@code null}
 * @param shortStatus the last line for a narrow panel, not {@code null}
 * @param statusHint the tooltip of the last line, not {@code null}
 * @param page the page shown instead of the list, or {@code null}
 */
public record ViewModel(HeaderModel header, BannerModel banner, List<TabModel> tabs, List<ChipModel> chips,
    IssueList list, String status, String shortStatus, String statusHint, PageModel page)
{
}
