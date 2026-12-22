/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import java.nio.file.Path;
import java.util.List;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.osgi.util.NLS;

import ru.jimmo.edt.sonarq.core.binding.BindingCandidate;
import ru.jimmo.edt.sonarq.core.binding.BindingConfidence;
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

/** The work behind the "Fill" button of the property page: what to put in the fields and what to say. */
final class BindingFill
{
    private final SonarConnection connection;

    private final Path projectFolder;

    /**
     * Creates the work for a project.
     *
     * @param connection the server connection, not {@code null}
     * @param projectFolder the EDT project folder, not {@code null}
     */
    BindingFill(SonarConnection connection, Path projectFolder)
    {
        this.connection = connection;
        this.projectFolder = projectFolder;
    }

    /**
     * What to do with the page.
     *
     * @param projectKey the project key to fill in, {@code null} to leave the field alone
     * @param pathPrefix the path prefix to fill in, {@code null} to leave the field alone
     * @param message the text for the user, not {@code null}
     * @param choices the projects the user has to choose from, empty when there is nothing to choose
     */
    record Outcome(String projectKey, String pathPrefix, String message, List<BindingCandidate> choices)
    {
        private static Outcome ofMessage(String message)
        {
            return new Outcome(null, null, message, List.of());
        }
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
     * Computes and verifies the path prefix for a known project key.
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
                boolean failed = check.outcome() == PrefixCheck.Outcome.FAILED;
                return new Outcome(null, failed ? null : check.prefix(), describe(check), List.of());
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
        // A client of its own, closed at once: the shared one belongs to the saved connection settings.
        try (SonarHttpClient client = new SonarHttpClient(connection))
        {
            return RequestCancellation.callWith(monitor, () -> work.run(new BindingFinder(client)));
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
            String found = proposal.confidence() == BindingConfidence.CONFIRMED
                ? Messages.PropertyPage_FindConfirmed : Messages.PropertyPage_FindLikely;
            return new Outcome(proposal.projectKey(), proposal.prefixCheck().prefix(),
                NLS.bind(found, proposal.projectName()) + ' ' + describe(proposal.prefixCheck()), List.of());
        }
        if (proposal.candidates().isEmpty())
        {
            return Outcome.ofMessage(NLS.bind(Messages.PropertyPage_FindNone,
                String.join(", ", proposal.searchedNames()))); //$NON-NLS-1$
        }
        return new Outcome(null, null, Messages.PropertyPage_NotChosen, proposal.candidates());
    }

    private static String describe(PrefixCheck check)
    {
        return switch (check.outcome())
        {
            case PASSED -> NLS.bind(Messages.PropertyPage_PrefixPassed, check.matched(), check.compared());
            case NO_FILES -> Messages.PropertyPage_PrefixNoFiles;
            case FAILED -> Messages.PropertyPage_PrefixFailed;
        };
    }
}
