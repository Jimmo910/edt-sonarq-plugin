/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.binding;

import static org.junit.Assert.assertEquals;

import java.util.Optional;

import org.junit.Test;

/** Tests for {@link RemoteAddress}. */
public class RemoteAddressTest
{
    private static void assertPath(String expected, String url)
    {
        assertEquals(url, Optional.of(expected), RemoteAddress.of(url).map(RemoteAddress::path));
    }

    @Test
    public void allAddressFormsOfARepositoryGiveOnePath()
    {
        assertPath("group/sub/repo", "ssh://git@git.example.org:36287/group/sub/repo.git");
        assertPath("group/sub/repo", "git@git.example.org:group/sub/repo.git");
        assertPath("group/sub/repo", "git.example.org:/group/sub/repo.git");
        assertPath("group/sub/repo", "https://code.example.org/group/sub/repo.git");
        assertPath("group/sub/repo", "https://user:secret@code.example.org:8443/group/sub/repo/");
        assertPath("group/sub/repo", " https://code.example.org/group/sub/repo ");
    }

    @Test
    public void theHostHasNoSchemeUserAndPort()
    {
        for (String url : new String[] {
            "ssh://git@git.example.org:36287/group/repo.git", "git@git.example.org:group/repo",
            "https://git.example.org/group/repo", "https://user:p@ss@git.example.org:8443/group/repo"})
        {
            assertEquals(url, "git.example.org", RemoteAddress.of(url).orElseThrow().host());
        }
    }

    @Test
    public void namesKeepTheirCharacters()
    {
        assertPath("group/repo.git.tools", "git@git.example.org:group/repo.git.tools.git");
        assertPath("group/a+b", "https://code.example.org/group/a+b.git");
        assertPath("группа/Торговля", "git@git.example.org:группа/Торговля.git");
        assertPath("group/Торг", "https://code.example.org/group/%D0%A2%D0%BE%D1%80%D0%B3");
        assertPath("group/100%", "https://code.example.org/group/100%");
    }

    @Test
    public void localPathsAndHostsWithoutAPathGiveNothing()
    {
        for (String url : new String[] {"", "/srv/git/repo.git", "../repo.git", "C:\\git\\repo.git",
            "C:/git/repo.git", "file:///srv/git/repo.git", "https://code.example.org", "https://code.example.org/"})
        {
            assertEquals(url, Optional.empty(), RemoteAddress.of(url));
        }
    }
}
