/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import java.util.function.Consumer;
import java.util.function.Function;

import org.eclipse.core.runtime.IProgressMonitor;

import ru.jimmo.edt.sonarq.core.binding.BindingCandidate;
import ru.jimmo.edt.sonarq.ui.Messages;

/**
 * The steps behind the "Fill" button: search, let the user choose if needed, check the chosen project, and
 * only then change the fields. Its methods run in the UI thread; only the {@link BindingFill} work does not.
 */
final class BindingFillFlow
{
    private final Form form;

    private final BindingFill fill;

    private final String projectName;

    BindingFillFlow(Form form, BindingFill fill, String projectName)
    {
        this.form = form;
        this.fill = fill;
        this.projectName = projectName;
    }

    /** The page as the flow sees it. */
    interface Form
    {
        /** Returns what is in the fields. */
        BindingFill.Fields fields();

        /** Fills both fields. */
        void setFields(BindingFill.Fields fields);

        /** Locks the fields and OK while the work runs; closing the page stays possible. */
        void setLocked(boolean locked);

        /** Shows a text beside the button. */
        void showResult(String text);

        /** Lets the user choose a project; {@code null} when nothing was chosen or the page is closed. */
        BindingCandidate choose(BindingFill.Outcome outcome);

        /** Runs work in a job and passes its outcome on in the UI thread, unless the page is closed by then. */
        void inBackground(Function<IProgressMonitor, BindingFill.Outcome> work, Consumer<BindingFill.Outcome> then);
    }

    /** Starts the search; for a key typed by hand without a prefix, only computes and checks the prefix. */
    void start()
    {
        BindingFill.Fields fields = form.fields();
        if (!fields.projectKey().isEmpty() && fields.pathPrefix().isEmpty())
        {
            run(monitor -> fill.checkPrefix(fields.projectKey(), monitor));
        }
        else
        {
            run(monitor -> fill.search(projectName, monitor));
        }
    }

    private void run(Function<IProgressMonitor, BindingFill.Outcome> work)
    {
        form.setLocked(true);
        form.showResult(Messages.PropertyPage_Searching);
        form.inBackground(work, this::finish);
    }

    private void finish(BindingFill.Outcome outcome)
    {
        form.setLocked(false);
        form.showResult(outcome.message());
        if (outcome.binding() != null)
        {
            form.setFields(outcome.binding());
        }
        if (!outcome.choices().isEmpty())
        {
            BindingCandidate chosen = form.choose(outcome);
            if (chosen != null)
            {
                run(monitor -> fill.checkPrefix(chosen.key(), monitor));
            }
        }
    }
}
