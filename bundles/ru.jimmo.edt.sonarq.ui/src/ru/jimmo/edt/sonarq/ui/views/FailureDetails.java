/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.views;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.osgi.util.NLS;

import ru.jimmo.edt.sonarq.core.analysis.SecretScrubber;
import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.ui.Messages;
import ru.jimmo.edt.sonarq.ui.ServerFailureMessages;
import ru.jimmo.edt.sonarq.ui.session.BindingState;
import ru.jimmo.edt.sonarq.ui.session.EngineStatus;
import ru.jimmo.edt.sonarq.ui.session.SessionState;

/** Collects everything known about a failure, for the user and for whoever helps him, but no credentials. */
final class FailureDetails
{
    /** Everything before the last at sign: a password may contain any character. */
    private static final String USER_INFO = "(?<=://).*@"; //$NON-NLS-1$

    private FailureDetails()
    {
    }

    /**
     * @param state the state of the session, not {@code null}
     * @return what is known about the last failed load of the server, or about the failed check of the whole project,
     *     never {@code null}
     */
    static String server(SessionState state)
    {
        List<String> lines = new ArrayList<>();
        boolean withoutServer = state.binding().kind() == BindingState.Kind.WITHOUT_SERVER;
        FailureKind failure = state.list().failure() != null ? state.list().failure()
            : state.scope().failure() != null ? state.scope().failure() : state.binding().failure();
        if (failure != null && !withoutServer)
        {
            String subject = state.list().failure() != null ? state.list().subject()
                : state.scope().failure() != null ? "" : state.binding().subject(); //$NON-NLS-1$
            lines.add(ServerFailureMessages.headline(failure, subject));
            lines.add(""); //$NON-NLS-1$
        }
        add(lines, Messages.Details_Project, state.project());
        if (!withoutServer)
        {
            add(lines, Messages.Details_Server, withoutUser(state.serverUrl()));
            add(lines, Messages.Details_ServerProject,
                state.binding().binding() != null ? state.binding().binding().projectKey() : null);
            add(lines, Messages.Details_Branch, state.scope().scope() != null ? state.scope().scope().branch() : null);
            add(lines, Messages.Details_Kind, failure != null ? failure.name() : null);
            add(lines, Messages.Details_Kind, state.scope().problem() != null ? state.scope().problem().name() : null);
        }
        addText(lines, state.list().detail());
        return text(lines);
    }

    /**
     * @param state the state of the session, not {@code null}
     * @return what is known about the failure of the live analysis, never {@code null}
     */
    static String live(SessionState state)
    {
        EngineStatus engine = state.engine();
        List<String> lines = new ArrayList<>();
        if (engine.problem() != null)
        {
            lines.add(SessionViewMapper.problem(engine));
            lines.add(""); //$NON-NLS-1$
        }
        add(lines, Messages.Details_Project, state.project());
        add(lines, Messages.Details_Kind, engine.problem() != null ? engine.problem().name() : null);
        if (engine.failure() != null)
        {
            add(lines, Messages.Details_Reason, engine.failure().reason().name());
            add(lines, Messages.Details_ExitCode,
                engine.failure().exitCode() != null ? engine.failure().exitCode().toString() : null);
        }
        addText(lines, engine.detail());
        return text(lines);
    }

    private static String text(List<String> lines)
    {
        return SecretScrubber.scrub(String.join(System.lineSeparator(), lines));
    }

    private static String withoutUser(String address)
    {
        return address == null ? null : address.replaceFirst(USER_INFO, SecretScrubber.REDACTED + '@');
    }

    private static void add(List<String> lines, String pattern, String value)
    {
        if (value != null && !value.isBlank())
        {
            lines.add(NLS.bind(pattern, value));
        }
    }

    private static void addText(List<String> lines, String text)
    {
        if (!text.isBlank())
        {
            lines.add(""); //$NON-NLS-1$
            lines.add(text.strip());
        }
    }
}
