/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.io.IOException;
import java.nio.file.Path;

/** A folder is not a mirror made by {@link MirrorWorkspace}, or not any more; nothing in it was changed. */
public final class NotAMirrorException extends IOException
{
    private static final long serialVersionUID = 1L;

    NotAMirrorException(Path folder)
    {
        super("Not a mirror folder: " + folder); //$NON-NLS-1$
    }
}
