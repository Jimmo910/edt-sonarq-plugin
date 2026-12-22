/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.model.IssueQuery;
import ru.jimmo.edt.sonarq.core.model.IssueSnapshot;
import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/** Tests for the check of the whole project without a server. */
public class WholeCheckTest
{
    private static final String MORE = SessionKit.TEXT + "MARK(2);\n";

    private static final Instant CHECKED = Instant.parse("2026-12-22T17:12:00Z");

    private SessionKit kit;

    @Before
    public void setUp() throws Exception
    {
        kit = new SessionKit();
        kit.host.withoutServer = true;
        kit.activate();
        kit.host.whole = found(issue("a", SessionKit.A), issue("b", SessionKit.B));
    }

    @After
    public void tearDown()
    {
        kit.close();
    }

    /** The report names a rule without its repository. */
    private SonarIssue issue(String key, String path)
    {
        String rule = FakeSonar.RULE.substring(FakeSonar.RULE.indexOf(':') + 1);
        return new SonarIssue(key, rule, SonarSeverity.MAJOR, SonarIssueType.CODE_SMELL,
            kit.host.name() + ':' + path, "found", 2);
    }

    private static IssueSnapshot found(SonarIssue... issues)
    {
        return new IssueSnapshot(new IssueQuery("p", null), List.of(issues), issues.length, CHECKED);
    }

    private void check()
    {
        kit.session.checkWholeProject();
        kit.scheduler.run();
    }

    @Test
    public void theResultTakesThePlaceOfTheListOfAServer()
    {
        assertEquals(ListState.Kind.EMPTY, kit.session.state().list().kind());
        check();
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
        assertEquals(ListState.Kind.LOADED, kit.session.state().list().kind());
        assertEquals(CHECKED, kit.session.issues().baseline().loadedAt());
        assertEquals(FakeSonar.RULE, kit.file(SessionKit.A).issues().getFirst().issue().ruleKey());
        assertTrue(kit.sonar.http.requests().isEmpty());
    }

    @Test
    public void laterChangesAreComparedWithTheCheckedText() throws Exception
    {
        check();
        kit.save(SessionKit.A, "// zero\n" + MORE);
        kit.scan();
        assertEquals("the known issue moved, the new one is added", List.of("a@3", "live@5"),
            kit.shown(SessionKit.A));
        kit.save(SessionKit.A, "// nothing\n");
        kit.scan();
        assertEquals("fixed", List.of(), kit.shown(SessionKit.A));
        assertEquals(List.of("b@2"), kit.shown(SessionKit.B));
    }

    @Test
    public void aModuleChangedBeforeTheCheckIsComparedWithThatText() throws Exception
    {
        kit.save(SessionKit.A, MORE);
        kit.scan();
        kit.host.whole = found(issue("a", SessionKit.A));
        check();
        kit.save(SessionKit.A, "// zero\n" + MORE);
        kit.scan();
        assertEquals("the check saw line 4 and did not report it", List.of("a@3"), kit.shown(SessionKit.A));
    }

    @Test
    public void aFailureKeepsTheEarlierListAndItsText()
    {
        check();
        kit.host.whole = null;
        check();
        ListState list = kit.session.state().list();
        assertEquals(ListState.Kind.STALE, list.kind());
        assertEquals(FailureKind.OTHER, list.failure());
        assertTrue(list.detail(), list.detail().startsWith("The engine is broken"));
        assertEquals(List.of("a@2"), kit.shown(SessionKit.A));
    }

    @Test
    public void theCheckCanBeCancelled()
    {
        kit.session.checkWholeProject();
        kit.session.cancelRefresh();
        kit.scheduler.run();
        assertNull(kit.session.state().list().progress());
        assertNull(kit.session.state().list().failure());
        assertEquals(List.of(), kit.shown(SessionKit.A));
        check();
        assertEquals("and started again", List.of("a@2"), kit.shown(SessionKit.A));
    }

    @Test
    public void withAServerNothingIsChecked()
    {
        check();
        kit.session.workWithoutServer(false);
        kit.scheduler.run();
        assertEquals("the list of the server", List.of("a2@2"), kit.shown(SessionKit.A));
        int before = kit.host.checks;
        check();
        assertEquals(before, kit.host.checks);
    }

    @Test
    public void aLoadOfTheServerCanBeCancelled()
    {
        kit.session.workWithoutServer(false);
        kit.scheduler.run();
        kit.session.refresh();
        kit.session.cancelRefresh();
        kit.scheduler.run();
        assertNull(kit.session.state().list().progress());
        assertEquals(List.of("a2@2"), kit.shown(SessionKit.A));
    }
}
