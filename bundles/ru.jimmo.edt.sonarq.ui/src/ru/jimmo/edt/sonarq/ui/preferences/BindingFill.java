/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.osgi.util.NLS;

import ru.jimmo.edt.sonarq.core.binding.BindingCandidate;
import ru.jimmo.edt.sonarq.core.binding.BindingEvidence;
import ru.jimmo.edt.sonarq.core.binding.BindingFinder;
import ru.jimmo.edt.sonarq.core.binding.BindingProposal;
import ru.jimmo.edt.sonarq.core.binding.PrefixCheck;
import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.RequestCancellation;
import ru.jimmo.edt.sonarq.core.client.SonarConnection;
import ru.jimmo.edt.sonarq.core.client.SonarHttpClient;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.ServerFailureMessages;
import ru.jimmo.edt.sonarq.ui.SonarqPlugin;

/**
 * The server work behind the "Fill" button of the property page: what to put in the fields and what to say.
 * It runs in a job.
 */
final class BindingFill
{
    private final Supplier<Optional<SonarConnection>> connection;

    private final Path projectFolder;

    /**
     * Creates the work for a project.
     *
     * @param connection creates the server connection, empty when no server is configured. It is called only
     *     when the work runs, because it reads the token from the secure storage.
     * @param projectFolder the EDT project folder, not {@code null}
     */
    BindingFill(Supplier<Optional<SonarConnection>> connection, Path projectFolder)
    {
        this.connection = connection;
        this.projectFolder = projectFolder;
    }

    /**
     * What to do with the page.
     *
     * @param binding the key and the prefix to fill in, always together, {@code null} to leave the fields alone
     * @param message the text for the user, not {@code null}
     * @param question what to ask when there are projects to choose from, not {@code null}
     * @param choices the projects the user has to choose from, the suggested one first, may be empty
     */
    record Outcome(Fields binding, String message, String question, List<BindingCandidate> choices)
    {
        private static Outcome ofMessage(String message)
        {
            return new Outcome(null, message, "", List.of()); //$NON-NLS-1$
        }

        private static Outcome ofFields(String projectKey, String pathPrefix, String message)
        {
            return new Outcome(new Fields(projectKey, pathPrefix), message, "", List.of()); //$NON-NLS-1$
        }
    }

    /**
     * The fields that belong together.
     *
     * @param projectKey the project key, not {@code null}
     * @param pathPrefix the path prefix, not {@code null}
     */
    record Fields(String projectKey, String pathPrefix)
    {
    }

    /** A part of the work that calls the server. */
    @FunctionalInterface
    private interface FinderWork
    {
        Outcome run(BindingFinder finder) throws SonarServerException;
    }

    /**
     * Searches for the SonarQube project.
     *
     * @param projectName the EDT project name, not {@code null}
     * @param monitor the monitor that cancels the search, not {@code null}
     * @return the outcome, never {@code null}
     * @throws OperationCanceledException if the monitor is cancelled
     */
    Outcome search(String projectName, IProgressMonitor monitor)
    {
        return run(monitor, finder -> describe(finder.find(projectFolder, projectName)));
    }

    /**
     * Computes and verifies the path prefix for a known project key. Without a verified prefix the fields are
     * left alone.
     *
     * @param projectKey the SonarQube project key, not {@code null}
     * @param monitor the monitor that cancels the check, not {@code null}
     * @return the outcome, never {@code null}
     * @throws OperationCanceledException if the monitor is cancelled
     */
    Outcome checkPrefix(String projectKey, IProgressMonitor monitor)
    {
        return run(monitor, finder ->
        {
            try
            {
                PrefixCheck check = finder.checkPrefix(projectFolder, projectKey);
                return switch (check.outcome())
                {
                    case PASSED -> Outcome.ofFields(projectKey, check.prefix(), describePassed(check));
                    case NO_FILES -> Outcome.ofMessage(NLS.bind(Messages.PropertyPage_NotFilledNoFiles, projectKey));
                    case FAILED -> Outcome.ofMessage(NLS.bind(Messages.PropertyPage_NotFilledMismatch, projectKey));
                };
            }
            catch (SonarServerException e)
            {
                if (e.getKind() == FailureKind.NOT_FOUND)
                {
                    return Outcome.ofMessage(NLS.bind(Messages.PropertyPage_KeyNotFound, projectKey));
                }
                throw e;
            }
        });
    }

    private Outcome run(IProgressMonitor monitor, FinderWork work)
    {
        try
        {
            Optional<SonarConnection> settings = connection.get();
            if (settings.isEmpty())
            {
                return Outcome.ofMessage(Messages.PropertyPage_NoServer);
            }
            // A client of its own, closed at once: the shared one belongs to the refresh.
            try (SonarHttpClient client = new SonarHttpClient(settings.get()))
            {
                return RequestCancellation.callWith(monitor, () -> work.run(new BindingFinder(client)));
            }
        }
        catch (SonarServerException e)
        {
            return Outcome.ofMessage(
                NLS.bind(Messages.PreferencePage_TestFailure, ServerFailureMessages.headline(e)));
        }
        catch (OperationCanceledException e)
        {
            throw e;
        }
        catch (RuntimeException e)
        {
            SonarqPlugin.getInstance().getLog().error(e.toString(), e);
            return Outcome.ofMessage(Messages.PreferencePage_TestUnexpected);
        }
    }

    private static Outcome describe(BindingProposal proposal)
    {
        if (proposal.isUsable())
        {
            PrefixCheck check = proposal.prefixCheck();
            String found = proposal.evidence() == BindingEvidence.REPOSITORY_ADDRESS
                ? Messages.PropertyPage_FindConfirmed : Messages.PropertyPage_FindLikely;
            return Outcome.ofFields(proposal.projectKey(), check.prefix(), NLS.bind(found, proposal.projectName())
                + ' ' + (check.passed() ? describePassed(check) : Messages.PropertyPage_PrefixNoFiles));
        }
        if (proposal.candidates().isEmpty())
        {
            return Outcome.ofMessage(NLS.bind(Messages.PropertyPage_FindNone,
                String.join(", ", proposal.searchedNames()))); //$NON-NLS-1$
        }
        String question = proposal.evidence() == BindingEvidence.NAME
            ? NLS.bind(Messages.PropertyPage_ConfirmName, proposal.projectName()) : Messages.PropertyPage_ChooseMessage;
        return new Outcome(null, Messages.PropertyPage_NotChosen, question, proposal.candidates());
    }

    private static String describePassed(PrefixCheck check)
    {
        return NLS.bind(Messages.PropertyPage_PrefixPassed, check.matched(), check.compared());
    }
}
