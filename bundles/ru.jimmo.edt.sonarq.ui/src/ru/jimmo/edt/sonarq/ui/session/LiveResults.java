/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.util.List;

import ru.jimmo.edt.sonarq.core.live.LiveDiagnostic;
import ru.jimmo.edt.sonarq.core.live.LiveRange;
import ru.jimmo.edt.sonarq.core.live.LiveResult;
import ru.jimmo.edt.sonarq.core.merge.LiveAnalysis;
import ru.jimmo.edt.sonarq.core.merge.SourceText;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.TextRange;

/** Turns the answers of the engine into what the store of issues compares. */
final class LiveResults
{
    private LiveResults()
    {
    }

    /**
     * @param result a complete result, not {@code null}
     * @param text the text it is about, not {@code null}
     * @param engine identifies the engine with its rules and metadata, not {@code null}
     * @param componentKey the key the server gives the module, not {@code null}
     * @return the analysis, never {@code null}
     */
    static LiveAnalysis toAnalysis(LiveResult result, SourceText text, String engine, String componentKey)
    {
        List<SonarIssue> issues =
            result.diagnostics().stream().map(diagnostic -> toIssue(diagnostic, componentKey)).toList();
        return new LiveAnalysis(engine, text, result.evaluatedRules(), issues);
    }

    /** The engine does not tell the type of a rule. The key stays empty, because the store makes its own identity. */
    private static SonarIssue toIssue(LiveDiagnostic diagnostic, String componentKey)
    {
        LiveRange range = diagnostic.range();
        return new SonarIssue("", diagnostic.ruleKey(), diagnostic.severity(), //$NON-NLS-1$
            SonarIssueType.CODE_SMELL, componentKey, diagnostic.message(), range.startLine() + 1, null,
            new TextRange(range.startLine() + 1, range.startColumn(), range.endLine() + 1, range.endColumn()), null);
    }
}
