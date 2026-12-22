/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.model;

/**
 * An open merge request (pull request) the server has analysed.
 *
 * @param key the key, usually the number in the repository hosting, not {@code null}
 * @param title the title, may be empty, not {@code null}
 * @param branch the source branch, not {@code null}
 * @param base the server branch the analysis compares with, empty when it was never analysed, not {@code null}
 * @param target the target branch in the repository, may be empty, not {@code null}
 * @param analysisDate the date of the last analysis as the server wrote it, may be empty, not {@code null}
 * @param url the address of the merge request, may be empty, not {@code null}
 */
public record MergeRequestInfo(String key, String title, String branch, String base, String target,
    String analysisDate, String url)
{
}
