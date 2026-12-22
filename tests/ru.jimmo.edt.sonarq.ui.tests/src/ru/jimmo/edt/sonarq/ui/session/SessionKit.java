/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.session;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.merge.FileIssues;
import ru.jimmo.edt.sonarq.core.merge.IssueOrigin;
import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.core.scope.TestRepository;
import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;

/**
 * A session with a git repository in a temporary folder, a server on a local port, engines without processes and a
 * clock of its own. The branch "feature" is checked out; it differs from "main", which "origin" has too, in nothing.
 */
final class SessionKit implements AutoCloseable
{
    static final String A = "src/CommonModules/A/Module.bsl";

    static final String B = "src/CommonModules/B/Module.bsl";

    static final String C = "src/CommonModules/C/Module.bsl";

    /** Line 2 is reported by the engine. */
    static final String TEXT = "// one\nMARK();\n// three\n";

    final Path folder;

    final TestRepository repository;

    final FakeSonar sonar = new FakeSonar();

    final FakeHost host;

    final ManualScheduler scheduler;

    final FakeEngines engines = new FakeEngines();

    final EngineSlot slot;

    ProjectSession session;

    SessionKit() throws Exception
    {
        this("trade-project", null);
    }

    /** Another project in the same workspace: with the same clock and the same place for an engine. */
    SessionKit(String name, SessionKit other) throws Exception
    {
        folder = Files.createTempDirectory("sonarq-session").toRealPath();
        repository = new TestRepository(folder.resolve("repository"));
        for (String path : List.of(A, B, C))
        {
            repository.write(path, TEXT);
            sonar.sources.put("main/" + path, TEXT);
        }
        repository.remoteBranch("main", repository.commit());
        repository.branch("feature");
        sonar.put("main", new FakeSonar.Issue("a2", A, 2), new FakeSonar.Issue("b2", B, 2));
        host = new FakeHost(name, repository.root(), folder.resolve("cache"), sonar.http.url());
        scheduler = other != null ? other.scheduler : new ManualScheduler();
        slot = other != null ? other.slot : new EngineSlot(scheduler);
        create(scheduler, ChangedModules.LIMIT);
    }

    /** Makes a new session of the same project, as after a restart of EDT. */
    void create(SessionScheduler used, int limit)
    {
        session = new ProjectSession(host, engines, slot, used, limit);
    }

    /** Lets somebody look at the project and does all the work that follows. */
    void activate()
    {
        session.activate();
        slot.setActive(session.engineClient());
        scheduler.run();
    }

    void unbound()
    {
        host.binding = new ProjectBinding("", "", "");
    }

    /** Saves a file as an editor does. */
    void save(String path, String text) throws IOException
    {
        repository.write(path, text);
        session.filesChanged(FileChanges.written(path));
        scheduler.run();
    }

    /** Lets the scan of git after a save happen. */
    void scan()
    {
        scheduler.advance(ChangeScan.PERIOD);
    }

    void edit(String path, String text)
    {
        session.editorChanged(path, text, true);
        scheduler.run();
    }

    /** A step in the middle of another one, see the hooks of {@link FakeHost} and {@link FakeEngines}. */
    static Runnable step(Callable<?> action)
    {
        return () ->
        {
            try
            {
                action.call();
            }
            catch (Exception e)
            {
                throw new AssertionError(e);
            }
        };
    }

    FileIssues file(String path)
    {
        return session.issues().files().get(path);
    }

    /** The shown issues of a file as "key@line", "live@line" for one the server does not know. */
    List<String> shown(String path)
    {
        FileIssues file = file(path);
        return file == null ? List.of() : file.issues().stream().map(SessionKit::describe).toList();
    }

    private static String describe(MergedIssue merged)
    {
        boolean server = merged.origin() == IssueOrigin.SERVER;
        return (server ? merged.id().value() : "live") + '@' + merged.issue().line();
    }

    /** The modules the last engine was asked about, in order. */
    List<String> asked()
    {
        return engines.last().requests.stream().map(FakeEngines.Request::module).toList();
    }

    void end()
    {
        session.dispose();
        scheduler.run();
    }

    @Override
    public void close()
    {
        session.dispose();
        scheduler.run();
        host.close();
        sonar.close();
        repository.close();
        TempDirectories.delete(folder);
    }
}
