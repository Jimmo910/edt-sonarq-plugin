/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.scope;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.model.SonarIssue;
import ru.jimmo.edt.sonarq.core.model.SonarIssueType;
import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/** Tests for {@link ChangedLinesIssueFilter}. */
public class ChangedLinesIssueFilterTest
{
    private static SonarIssue issue(String componentKey, int line)
    {
        return new SonarIssue("key", "rule", SonarSeverity.MAJOR, SonarIssueType.CODE_SMELL, componentKey,
            "message", line);
    }

    private static ChangedLines fake(File workTree, Set<String> changedFileLine, Set<String> changedFiles)
    {
        return new ChangedLines()
        {
            @Override
            public boolean available()
            {
                return true;
            }

            @Override
            public File workTreeRoot()
            {
                return workTree;
            }

            @Override
            public boolean isChanged(String path, int line)
            {
                return line <= 0 ? changedFiles.contains(path) : changedFileLine.contains(path + "#" + line);
            }
        };
    }

    private static List<SonarIssue> keepChanged(List<SonarIssue> issues, String projectKey, Path projectRoot,
        ChangedLines changed)
    {
        return issues.stream().filter(ChangedLinesIssueFilter.onChanged(projectKey, projectRoot, changed)).toList();
    }

    @Test
    public void keepsOnlyChangedLinesWhenProjectIsRepoRoot()
    {
        Path root = Path.of("C:/repo/proj");
        SonarIssue kept = issue("proj:src/CommonModules/A/Module.bsl", 10);
        SonarIssue dropped = issue("proj:src/CommonModules/A/Module.bsl", 11);
        ChangedLines cl = fake(root.toFile(), Set.of("src/CommonModules/A/Module.bsl#10"), Set.of());

        List<SonarIssue> out = keepChanged(List.of(kept, dropped), "proj", root, cl);

        assertEquals(List.of(kept), out);
    }

    @Test
    public void prefixesPathWhenProjectIsRepoSubdir()
    {
        Path repo = Path.of("C:/repo");
        Path proj = repo.resolve("apps/erp");
        SonarIssue kept = issue("erp:src/CommonModules/A/Module.bsl", 5);
        ChangedLines cl = fake(repo.toFile(), Set.of("apps/erp/src/CommonModules/A/Module.bsl#5"), Set.of());

        List<SonarIssue> out = keepChanged(List.of(kept), "erp", proj, cl);

        assertEquals(1, out.size());
    }

    @Test
    public void unavailableChangedLinesPassesEverythingThrough()
    {
        ChangedLines unavailable = new ChangedLines()
        {
            @Override
            public boolean available()
            {
                return false;
            }

            @Override
            public File workTreeRoot()
            {
                return null;
            }

            @Override
            public boolean isChanged(String p, int l)
            {
                return false;
            }
        };
        List<SonarIssue> in = List.of(issue("p:src/M.bsl", 1));
        assertEquals(in, keepChanged(in, "p", Path.of("C:/p"), unavailable));
    }

    @Test
    public void fileLevelIssueKeptWhenFileChanged()
    {
        Path root = Path.of("C:/repo/proj");
        SonarIssue fileLevel = issue("proj:src/CommonModules/A/Module.bsl", 0);
        ChangedLines cl = fake(root.toFile(), Set.of(), Set.of("src/CommonModules/A/Module.bsl"));
        assertEquals(List.of(fileLevel),
            keepChanged(List.of(fileLevel), "proj", root, cl));
    }

    @Test
    public void issueOutsideProjectKeyIsKeptEvenWhenNothingChanged()
    {
        Path root = Path.of("C:/repo/proj");
        SonarIssue outsideProject = issue("otherProject:src/X.bsl", 999);
        ChangedLines cl = fake(root.toFile(), Set.of(), Set.of());

        List<SonarIssue> out = keepChanged(List.of(outsideProject), "proj", root, cl);

        assertEquals(List.of(outsideProject), out);
    }

    @Test
    public void nonAncestorWorkTreeFailsOpenAndKeepsEverything()
    {
        // workTreeRoot ("C:/a") is a sibling of projectRoot ("C:/b/proj"), not an ancestor: relativize()
        // would normalize to a ".."-leading path. The filter must fail open (keep everything) instead of
        // silently dropping every issue because no repo path can ever match such a prefix.
        Path workTree = Path.of("C:/a");
        Path proj = Path.of("C:/b/proj");
        SonarIssue kept = issue("proj:src/CommonModules/A/Module.bsl", 10);
        ChangedLines cl = fake(workTree.toFile(), Set.of(), Set.of());

        List<SonarIssue> out = keepChanged(List.of(kept), "proj", proj, cl);

        assertEquals(List.of(kept), out);
    }

    @Test
    public void differentRootsFailOpenWithoutThrowing()
    {
        // workTreeRoot ("C:/wt") and projectRoot ("D:/proj") have different roots: Path.relativize() throws
        // IllegalArgumentException for this pair on the JVM. keepChanged must not let that escape - it would
        // otherwise kill the refresh Job, which only catches IOException/InterruptedException.
        Path workTree = Path.of("C:/wt");
        Path proj = Path.of("D:/proj");
        SonarIssue kept = issue("proj:src/CommonModules/A/Module.bsl", 10);
        ChangedLines cl = fake(workTree.toFile(), Set.of(), Set.of());

        List<SonarIssue> out = keepChanged(List.of(kept), "proj", proj, cl);

        assertEquals(List.of(kept), out);
    }
}
