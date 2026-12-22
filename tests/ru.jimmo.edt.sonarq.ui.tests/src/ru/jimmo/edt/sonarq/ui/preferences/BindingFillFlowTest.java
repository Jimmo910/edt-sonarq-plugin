/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.osgi.util.NLS;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;
import ru.jimmo.edt.sonarq.core.binding.BindingCandidate;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.StubSonarServer;
import ru.jimmo.edt.sonarq.ui.Messages;

/** Tests for {@link BindingFillFlow} with a form that runs the background work when the test says so. */
public class BindingFillFlowTest
{
    private static final BindingFill.Fields OLD = new BindingFill.Fields("old", "old/prefix");

    private final FakeForm form = new FakeForm();

    private StubSonarServer server;

    private Path folder;

    private int connections;

    @Before
    public void setUp() throws IOException
    {
        server = new StubSonarServer();
        folder = Files.createTempDirectory("sonarq-flow-test");
        Files.createDirectories(folder.resolve("src"));
        Files.createFile(folder.resolve("src/a.bsl"));
        server.respond("/api/components/search", 200, "{\"components\":[{\"key\":\"k1\",\"name\":\"Trade\"}]}");
    }

    @After
    public void tearDown()
    {
        server.close();
        TempDirectories.delete(folder);
    }

    private void serveFile(String path)
    {
        server.respond("/api/components/tree", 200, "{\"components\":[{\"path\":\"" + path + "\"}]}");
    }

    private void start()
    {
        BindingFill fill = new BindingFill(() ->
        {
            connections++;
            return Optional.of(SonarConnection.of(server.url(), "token", 10));
        }, folder);
        new BindingFillFlow(form, fill, "Trade").start();
    }

    /** The connection needs the secure storage, which must not be read in the UI thread. */
    @Test
    public void theConnectionIsCreatedOnlyByTheBackgroundWork()
    {
        serveFile("src/a.bsl");
        start();
        assertEquals(0, connections);
        form.runWork();
        assertEquals(1, connections);
    }

    @Test
    public void aChosenProjectIsFilledOnlyAfterTheCheck()
    {
        serveFile("src/a.bsl");
        form.choice = new BindingCandidate("k1", "Trade", true);
        start();
        assertTrue(form.locked);
        assertEquals(Messages.PropertyPage_Searching, form.result);

        form.runWork();
        assertTrue(form.locked);
        assertEquals(OLD, form.fields);

        form.runWork();
        assertFalse(form.locked);
        assertEquals(new BindingFill.Fields("k1", ""), form.fields);
        assertNull(form.work);
    }

    @Test
    public void aFailedCheckLeavesBothFields()
    {
        serveFile("other/b.bsl");
        form.choice = new BindingCandidate("k1", "Trade", true);
        start();
        form.runWork();
        form.runWork();
        assertFalse(form.locked);
        assertEquals(OLD, form.fields);
        assertEquals(NLS.bind(Messages.PropertyPage_NotFilledMismatch, "k1"), form.result);
    }

    @Test
    public void aServerFailureUnlocksAndLeavesBothFields()
    {
        server.respond("/api/components/tree", 403, "");
        start();
        form.runWork();
        assertFalse(form.locked);
        assertEquals(OLD, form.fields);
        assertNull(form.work);
    }

    @Test
    public void aCancelledChoiceChangesNothing()
    {
        serveFile("src/a.bsl");
        start();
        form.runWork();
        assertFalse(form.locked);
        assertEquals(OLD, form.fields);
        assertEquals(Messages.PropertyPage_NotChosen, form.result);
        assertNull(form.work);
    }

    @Test
    public void aTypedKeyWithoutAPrefixIsCheckedAndNotSearchedFor()
    {
        serveFile("src/a.bsl");
        form.fields = new BindingFill.Fields("typed", "");
        start();
        form.runWork();
        assertEquals(new BindingFill.Fields("typed", ""), form.fields);
        assertEquals(NLS.bind(Messages.PropertyPage_PrefixPassed, 1, 1), form.result);
        assertEquals(1, server.requests().size());
    }

    /** The page without widgets. */
    private static final class FakeForm implements BindingFillFlow.Form
    {
        private BindingFill.Fields fields = OLD;

        private boolean locked;

        private String result;

        private BindingCandidate choice;

        private Function<IProgressMonitor, BindingFill.Outcome> work;

        private Consumer<BindingFill.Outcome> then;

        private void runWork()
        {
            Function<IProgressMonitor, BindingFill.Outcome> current = work;
            work = null;
            then.accept(current.apply(new NullProgressMonitor()));
        }

        @Override
        public BindingFill.Fields fields()
        {
            return fields;
        }

        @Override
        public void setFields(BindingFill.Fields newFields)
        {
            fields = newFields;
        }

        @Override
        public void setLocked(boolean newLocked)
        {
            locked = newLocked;
        }

        @Override
        public void showResult(String text)
        {
            result = text;
        }

        @Override
        public BindingCandidate choose(BindingFill.Outcome outcome)
        {
            return choice;
        }

        @Override
        public void inBackground(Function<IProgressMonitor, BindingFill.Outcome> newWork,
            Consumer<BindingFill.Outcome> newThen)
        {
            work = newWork;
            then = newThen;
        }
    }
}
