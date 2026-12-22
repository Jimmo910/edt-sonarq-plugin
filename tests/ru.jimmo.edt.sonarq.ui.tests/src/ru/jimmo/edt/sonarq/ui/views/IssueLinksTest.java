/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import static org.junit.Assert.assertEquals;

import java.util.Optional;

import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.Region;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.merge.IssueId;
import ru.jimmo.edt.sonarq.core.merge.IssueOrigin;
import ru.jimmo.edt.sonarq.core.merge.IssuePlace;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.merge.Novelty;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;
import ru.jimmo.edt.sonarq.ui.issues.Samples;
import ru.jimmo.edt.sonarq.ui.markers.IssueSamples;
import ru.jimmo.edt.sonarq.ui.session.BindingState;
import ru.jimmo.edt.sonarq.ui.session.SessionState;

/** Tests for {@link IssueLinks} and {@link IssueNavigation}. */
public class IssueLinksTest
{
    private static final MergedIssue SERVER_ISSUE = Samples.order().issues().getFirst();

    private static MergedIssue with(SonarIssueType type, String requestKey)
    {
        SonarIssue old = SERVER_ISSUE.issue();
        SonarIssue issue = new SonarIssue("K1", old.ruleKey(), old.severity(), type, old.componentKey(), old.message(),
            old.line());
        return new MergedIssue(new IssueId(IssueOrigin.SERVER, "K1"), SERVER_ISSUE.path(), issue, IssueOrigin.SERVER,
            IssuePlace.LINE, 1, requestKey, Novelty.KNOWN, false);
    }

    @Test
    public void anIssueOfTheServerHasAPage()
    {
        SessionState state = SessionSamples.good();
        assertEquals("https://sonar.example.com/project/issues?id=trade+key&branch=main&open=K1",
            IssueLinks.page(state, with(SonarIssueType.CODE_SMELL, null)).orElseThrow());
        assertEquals("https://sonar.example.com/project/issues?id=trade+key&pullRequest=147&open=K2",
            IssueLinks.page(state, with(SonarIssueType.CODE_SMELL, "K2")).orElseThrow());
        assertEquals("https://sonar.example.com/security_hotspots?id=trade+key&branch=main&hotspots=K1",
            IssueLinks.page(state, with(SonarIssueType.SECURITY_HOTSPOT, null)).orElseThrow());
    }

    @Test
    public void aLiveIssueAndAProjectWithoutAServerHaveNone()
    {
        assertEquals(Optional.empty(),
            IssueLinks.page(SessionSamples.good(), Samples.orders().issues().getFirst()));
        SessionState alone =
            SessionSamples.bound(new BindingState(BindingState.Kind.WITHOUT_SERVER, null, null, null));
        assertEquals(Optional.empty(), IssueLinks.page(alone, SERVER_ISSUE));
    }

    @Test
    public void theCodeIsFoundByTheAnnotationThenByTheLine()
    {
        Document document = new Document("А = 1;\n\tБ = 2;\n");
        MergedIssue second = IssueSamples.live("k", 2, document.get());
        assertEquals(new Region(3, 4), IssueNavigation.placeOf(document, new Position(3, 4), second));
        assertEquals("the text of the line", new Region(8, 6), IssueNavigation.placeOf(document, null, second));
        MergedIssue unknown =
            IssueSamples.issue("u", SonarSeverity.MAJOR, IssuePlace.UNKNOWN, 0, null, null);
        assertEquals(new Region(0, 0), IssueNavigation.placeOf(document, null, unknown));
    }
}
