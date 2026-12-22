/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.binding;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import ru.jimmo.edt.sonarq.core.client.IBindingClient;
import ru.jimmo.edt.sonarq.core.client.SonarServerException;
import ru.jimmo.edt.sonarq.core.mapping.ComponentPathMapper;
import ru.jimmo.edt.sonarq.core.model.ResultPage;

/** Finds the path prefix under which the files of a SonarQube project are the files of an EDT project. */
final class PrefixChecker
{
    /** A project may have tens of thousands of files; the first pages are a sufficient sample. */
    static final int MAX_PAGES = 4;

    private final IBindingClient client;

    private final Path projectFolder;

    /** The prefix of the project folder in its repository, empty when there is no repository. */
    private final String computedPrefix;

    PrefixChecker(IBindingClient client, Path projectFolder, String computedPrefix)
    {
        this.client = client;
        this.projectFolder = projectFolder;
        this.computedPrefix = computedPrefix;
    }

    /**
     * Compares the files of a SonarQube project with the local ones.
     *
     * <p>Besides the computed prefix the empty one is tried: the scanner may have been run from the project
     * folder. The computed prefix is also tried in the composed Unicode form, which is how git usually stores
     * names that macOS keeps decomposed.
     *
     * @param projectKey the SonarQube project key, not {@code null}
     * @return the result, never {@code null}
     * @throws SonarServerException if the files cannot be listed
     */
    PrefixCheck check(String projectKey) throws SonarServerException
    {
        Set<String> prefixes = new LinkedHashSet<>();
        prefixes.add(computedPrefix);
        prefixes.add(Normalizer.normalize(computedPrefix, Normalizer.Form.NFC));
        prefixes.add(""); //$NON-NLS-1$
        List<Tally> tallies = new ArrayList<>();
        prefixes.forEach(prefix -> tallies.add(new Tally(prefix)));
        int seen = 0;
        for (int page = 1; page <= MAX_PAGES; page++)
        {
            ResultPage<String> files = client.projectFilesPage(projectKey, page);
            for (String file : files.items())
            {
                tallies.forEach(tally -> tally.add(projectKey, file));
            }
            seen += files.items().size();
            Tally best = best(tallies);
            if (best != null)
            {
                return new PrefixCheck(PrefixCheck.Outcome.PASSED, best.prefix, best.matched, best.compared);
            }
            if (!files.hasNext())
            {
                break;
            }
        }
        return new PrefixCheck(seen == 0 ? PrefixCheck.Outcome.NO_FILES : PrefixCheck.Outcome.FAILED,
            computedPrefix, 0, seen);
    }

    /** Returns the passed prefix with the most matches, the earlier one of equals, or {@code null}. */
    private static Tally best(List<Tally> tallies)
    {
        Tally best = null;
        for (Tally tally : tallies)
        {
            if (tally.passed() && (best == null || tally.matched > best.matched))
            {
                best = tally;
            }
        }
        return best;
    }

    /** Counts the server paths under one prefix. */
    private final class Tally
    {
        private final String prefix;

        private int matched;

        private int compared;

        private Tally(String prefix)
        {
            this.prefix = prefix;
        }

        private void add(String projectKey, String file)
        {
            Optional<String> relative =
                ComponentPathMapper.toProjectRelativePath(projectKey + ':' + file, projectKey, prefix);
            if (relative.isPresent())
            {
                compared++;
                if (existsLocally(relative.get()))
                {
                    matched++;
                }
            }
        }

        /** A majority is required, so a common file such as README.md does not prove a wrong prefix. */
        private boolean passed()
        {
            return matched * 2 > compared;
        }

        private boolean existsLocally(String relative)
        {
            try
            {
                return Files.isRegularFile(projectFolder.resolve(relative));
            }
            catch (InvalidPathException e)
            {
                return false;
            }
        }
    }
}
