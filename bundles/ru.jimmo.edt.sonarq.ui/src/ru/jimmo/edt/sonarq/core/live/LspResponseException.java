/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

/** The server answered a request with an error. */
final class LspResponseException extends Exception
{
    private static final long serialVersionUID = 1L;

    private final int code;

    LspResponseException(int code, String message)
    {
        super(message);
        this.code = code;
    }

    int code()
    {
        return code;
    }
}
