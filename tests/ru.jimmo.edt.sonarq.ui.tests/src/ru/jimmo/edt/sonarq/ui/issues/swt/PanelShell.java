/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.junit.Assume;

import ru.jimmo.edt.sonarq.core.merge.MergedIssue;
import ru.jimmo.edt.sonarq.ui.issues.IssuesActions;
import ru.jimmo.edt.sonarq.ui.issues.IssuesActions.Failure;
import ru.jimmo.edt.sonarq.ui.issues.IssuesPresenter;
import ru.jimmo.edt.sonarq.ui.issues.RuleTexts;
import ru.jimmo.edt.sonarq.ui.issues.Samples;
import ru.jimmo.edt.sonarq.ui.issues.ViewInput;

/** A window with the panel on a virtual display. The tests that need it are skipped without a display. */
final class PanelShell implements AutoCloseable
{
    /** The actions the panel asked for. */
    final List<String> actions = new ArrayList<>();

    final Display display;

    final Shell shell;

    final IssuesPanel panel;

    PanelShell(int width, int height, ViewInput input)
    {
        this(width, height, input, Samples.rules());
    }

    PanelShell(int width, int height, ViewInput input, RuleTexts rules)
    {
        display = Display.getDefault();
        shell = new Shell(display, SWT.NO_TRIM);
        shell.setLayout(new FillLayout());
        shell.setBounds(0, 0, width, height);
        panel = new IssuesPanel(shell, new IssuesPresenter(rules, Samples.clock()), new Recorder());
        panel.setInput(input);
        shell.open();
        settle();
    }

    static void assumeDisplay()
    {
        Assume.assumeTrue("needs a virtual display",
            System.getProperty("os.name").startsWith("Linux") && System.getenv("DISPLAY") != null);
    }

    /** Lets the toolkit lay out and paint. */
    void settle()
    {
        run(Duration.ofMillis(300), () -> false);
    }

    void run(Duration limit, BooleanSupplier done)
    {
        long end = System.nanoTime() + limit.toNanos();
        while (System.nanoTime() < end && !done.getAsBoolean())
        {
            if (!display.readAndDispatch())
            {
                try
                {
                    Thread.sleep(5);
                }
                catch (InterruptedException e)
                {
                    throw new AssertionError(e);
                }
            }
        }
    }

    @Override
    public void close()
    {
        shell.dispose();
        while (display.readAndDispatch())
        {
            continue;
        }
    }

    /** Writes down the actions. */
    private final class Recorder implements IssuesActions
    {
        @Override
        public void refresh()
        {
            actions.add("refresh");
        }

        @Override
        public void cancel()
        {
            actions.add("cancel");
        }

        @Override
        public void openSettings()
        {
            actions.add("settings");
        }

        @Override
        public void connect()
        {
            actions.add("connect");
        }

        @Override
        public void workWithoutServer()
        {
            actions.add("without server");
        }

        @Override
        public void enableLive()
        {
            actions.add("enable live");
        }

        @Override
        public void checkProject()
        {
            actions.add("check project");
        }

        @Override
        public void hideNotice()
        {
            actions.add("hide notice");
        }

        @Override
        public void chooseProject(String projectId)
        {
            actions.add("project " + projectId);
        }

        @Override
        public void chooseScope(String scopeId)
        {
            actions.add("scope " + scopeId);
        }

        @Override
        public void confirmProposedProject()
        {
            actions.add("confirm");
        }

        @Override
        public void chooseServerProject()
        {
            actions.add("choose");
        }

        @Override
        public void openIssue(MergedIssue issue)
        {
            actions.add("open " + issue.issue().line());
        }

        @Override
        public void suppress(MergedIssue issue)
        {
            actions.add("suppress " + issue.issue().line());
        }

        @Override
        public void openRule(String ruleKey)
        {
            actions.add("rule " + ruleKey);
        }

        @Override
        public void retry(Failure failure)
        {
            actions.add("retry " + failure);
        }

        @Override
        public void showDetails(Failure failure)
        {
            actions.add("details " + failure);
        }
    }
}
