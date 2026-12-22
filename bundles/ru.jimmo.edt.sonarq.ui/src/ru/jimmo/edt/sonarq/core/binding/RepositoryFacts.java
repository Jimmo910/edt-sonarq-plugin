/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.binding;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.StringJoiner;

import org.eclipse.jgit.errors.ConfigInvalidException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileBasedConfig;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.util.FS;

/**
 * What the git repository around an EDT project folder tells about it.
 *
 * <p>The repository is located here and not by JGit, because JGit 6 does not read the shared configuration
 * of a linked worktree and takes a wrong folder for its root.
 *
 * @param root the working tree root: of the worktree or the submodule when the project is in one
 * @param commonDir the git directory with the configuration and the branches, shared by linked worktrees
 * @param prefix the {@code /}-separated path of the project folder in the working tree, empty for the root
 * @param remoteUrls the remote addresses, those of {@code origin} first; they may contain credentials
 */
public record RepositoryFacts(Path root, Path commonDir, String prefix, List<String> remoteUrls)
{
    private static final String GITDIR = "gitdir:"; //$NON-NLS-1$

    private static final String REMOTE = "remote"; //$NON-NLS-1$

    /** Defensively copies {@code remoteUrls}. */
    public RepositoryFacts
    {
        remoteUrls = List.copyOf(remoteUrls);
    }

    /**
     * Reads the facts about a project folder.
     *
     * @param projectFolder the project folder, not {@code null}
     * @return the facts, or empty when the folder is not in a git working tree or git data cannot be read
     */
    public static Optional<RepositoryFacts> read(Path projectFolder)
    {
        try
        {
            Path folder = projectFolder.toRealPath();
            for (Path root = folder; root != null; root = root.getParent())
            {
                Path dotGit = root.resolve(Constants.DOT_GIT);
                Path gitDir = Files.isRegularFile(dotGit) ? linkedGitDir(dotGit) : dotGit;
                if (Files.isRegularFile(gitDir.resolve(Constants.HEAD)))
                {
                    Path commonDir = commonDir(gitDir);
                    return Optional.of(
                        new RepositoryFacts(root, commonDir, prefix(root, folder), remoteUrls(commonDir)));
                }
                if (Files.isRegularFile(dotGit))
                {
                    // A broken link: the outer repository, if any, does not own these files.
                    return Optional.empty();
                }
            }
            return Optional.empty();
        }
        catch (IOException | ConfigInvalidException | InvalidPathException e)
        {
            return Optional.empty();
        }
    }

    /**
     * Returns the addresses of the remotes.
     *
     * @return the distinct addresses, {@code origin} first, never {@code null}
     */
    public List<RemoteAddress> remotes()
    {
        return remoteUrls.stream().map(RemoteAddress::of).flatMap(Optional::stream).distinct().toList();
    }

    /**
     * Returns the {@code group/sub/repo} paths of the remotes.
     *
     * @return the distinct paths, {@code origin} first, never {@code null}
     */
    public List<String> remotePaths()
    {
        return remotes().stream().map(RemoteAddress::path).distinct().toList();
    }

    /**
     * Returns the names this repository goes by.
     *
     * @return the distinct last elements of the remote paths, or the name of the main working tree folder
     *     when there are no remotes, never {@code null}
     */
    public List<String> repositoryNames()
    {
        List<String> names =
            remotePaths().stream().map(path -> path.substring(path.lastIndexOf('/') + 1)).distinct().toList();
        if (!names.isEmpty())
        {
            return names;
        }
        boolean insideMainTree = commonDir.endsWith(Constants.DOT_GIT);
        Path name = insideMainTree ? commonDir.getParent().getFileName() : root.getFileName();
        return name == null ? List.of() : List.of(name.toString());
    }

    /**
     * Lists the local branches.
     *
     * @return the short branch names, never {@code null}
     * @throws IOException when the repository cannot be read
     */
    public List<String> localBranches() throws IOException
    {
        try (Repository repository = new FileRepositoryBuilder().setGitDir(commonDir.toFile()).build())
        {
            List<String> names = new ArrayList<>();
            for (Ref ref : repository.getRefDatabase().getRefsByPrefix(Constants.R_HEADS))
            {
                names.add(Repository.shortenRefName(ref.getName()));
            }
            return names;
        }
    }

    /**
     * Returns the git directory of the working tree itself. A linked worktree has its own one with HEAD and the
     * index, apart from {@link #commonDir()}.
     *
     * @return the directory, never {@code null}
     * @throws IOException when the link to it cannot be read
     */
    public Path gitDir() throws IOException
    {
        Path dotGit = root.resolve(Constants.DOT_GIT);
        return Files.isRegularFile(dotGit) ? linkedGitDir(dotGit) : dotGit;
    }

    /** Leaves out the remote addresses, which may contain credentials. */
    @Override
    public String toString()
    {
        return "RepositoryFacts[root=" + root + ", prefix=" + prefix + ']'; //$NON-NLS-1$ //$NON-NLS-2$
    }

    /** A worktree and a submodule have a {@code .git} file that points to their git directory. */
    private static Path linkedGitDir(Path dotGit) throws IOException
    {
        String content = Files.readString(dotGit).trim();
        String target = content.startsWith(GITDIR) ? content.substring(GITDIR.length()).trim() : ""; //$NON-NLS-1$
        return dotGit.resolveSibling(target).normalize();
    }

    private static Path commonDir(Path gitDir) throws IOException
    {
        Path link = gitDir.resolve("commondir"); //$NON-NLS-1$
        return Files.isRegularFile(link) ? gitDir.resolve(Files.readString(link).trim()).normalize() : gitDir;
    }

    private static String prefix(Path root, Path folder)
    {
        StringJoiner prefix = new StringJoiner("/"); //$NON-NLS-1$
        for (Path element : root.relativize(folder))
        {
            prefix.add(element.toString());
        }
        return prefix.toString();
    }

    private static List<String> remoteUrls(Path commonDir) throws IOException, ConfigInvalidException
    {
        FileBasedConfig config =
            new FileBasedConfig(commonDir.resolve(Constants.CONFIG).toFile(), FS.DETECTED);
        config.load();
        List<String> urls = new ArrayList<>(
            List.of(config.getStringList(REMOTE, Constants.DEFAULT_REMOTE_NAME, "url"))); //$NON-NLS-1$
        for (String remote : config.getSubsections(REMOTE))
        {
            if (!Constants.DEFAULT_REMOTE_NAME.equals(remote))
            {
                urls.addAll(List.of(config.getStringList(REMOTE, remote, "url"))); //$NON-NLS-1$
            }
        }
        return urls;
    }
}
