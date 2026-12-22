/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import org.eclipse.osgi.util.NLS;

import ru.jimmo.edt.sonarq.core.settings.ProjectBinding;
import ru.jimmo.edt.sonarq.ui.Messages;

/** Says where the issues of a workspace project come from now. */
final class BindingInWords
{
    private BindingInWords()
    {
    }

    /**
     * @param explicit the binding set in the project, not {@code null}
     * @param effective the binding in use, not {@code null}
     * @param withoutServer whether the project is used without a server
     * @param serverKnown whether the address of the server is set
     * @return one or two sentences, never {@code null}
     */
    static String describe(ProjectBinding explicit, ProjectBinding effective, boolean withoutServer,
        boolean serverKnown)
    {
        if (withoutServer)
        {
            return Messages.PropertyPage_NowWithoutServer;
        }
        if (!serverKnown)
        {
            return Messages.PropertyPage_NoServer;
        }
        if (explicit.isConfigured())
        {
            return NLS.bind(Messages.PropertyPage_NowExplicit, explicit.projectKey());
        }
        if (!effective.isConfigured())
        {
            return Messages.PropertyPage_NowNone;
        }
        return NLS.bind(Messages.PropertyPage_AutomaticBinding, effective.projectKey());
    }
}
