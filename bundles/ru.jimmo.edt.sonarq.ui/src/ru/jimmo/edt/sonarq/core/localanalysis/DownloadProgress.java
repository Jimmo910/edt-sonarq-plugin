/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.localanalysis;

/**
 * Follows the download of the language server. A progress monitor given to
 * {@link BslServerInstaller#ensureServer} that also implements this interface is told the size.
 */
public interface DownloadProgress
{
    /**
     * Called in the thread that downloads, for every piece.
     *
     * @param bytesRead the number of bytes read so far
     * @param totalBytes the size of the file, not positive when it is not known
     */
    void downloaded(long bytesRead, long totalBytes);
}
