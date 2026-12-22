/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

/**
 * What a refresh of the mirror has done.
 *
 * @param copied the number of new or changed metadata files
 * @param created the number of new modules
 * @param removed the number of removed files and folders
 */
public record MirrorChanges(int copied, int created, int removed)
{
    /**
     * Tells whether the mirror differs from its previous state. A running engine does not notice that; it has to
     * be restarted to see the new metadata.
     *
     * @return {@code true} if anything was changed
     */
    public boolean any()
    {
        return copied + created + removed > 0;
    }
}
