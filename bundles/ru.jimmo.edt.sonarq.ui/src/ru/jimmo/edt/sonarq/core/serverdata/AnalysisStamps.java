/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.serverdata;

import ru.jimmo.edt.sonarq.core.client.IServerDataClient;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.model.AnalysedScope;
import ru.jimmo.edt.sonarq.core.model.AnalysisStamp;

/** Reads which analysis is the last one. */
final class AnalysisStamps
{
    private AnalysisStamps()
    {
    }

    /**
     * @param client the client, not {@code null}
     * @param scope the branch or the merge request, not {@code null}
     * @return the stamp, {@link AnalysisStamp#UNKNOWN} when the server refuses to tell, never {@code null}
     * @throws SonarServerException if the call fails for another reason
     */
    static AnalysisStamp read(IServerDataClient client, AnalysedScope scope) throws SonarServerException
    {
        try
        {
            return client.lastAnalysis(scope);
        }
        catch (SonarServerException e)
        {
            return switch (e.getKind())
            {
                case UNAUTHORIZED, FORBIDDEN, NOT_FOUND -> AnalysisStamp.UNKNOWN;
                default -> throw e;
            };
        }
    }
}
