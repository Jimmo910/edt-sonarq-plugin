/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import ru.jimmo.edt.sonarq.core.client.FailureKind;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;

/** Keeps an interruption of the thread from being taken for an answer of the server. */
final class Interruption
{
    private Interruption()
    {
    }

    static void rethrow(SonarServerException failure) throws SonarServerException
    {
        if (failure.getKind() == FailureKind.INTERRUPTED)
        {
            throw failure;
        }
    }
}
