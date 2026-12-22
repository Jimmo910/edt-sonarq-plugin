/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.binding;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.StoredConfig;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;

/** Tests for {@link BindingFinder}: the repository is group/sub/trade, the project is in its folder conf. */
public class BindingFinderTest
{
    /** The host of the remote. */
    private static final String WEB = "https://git.example.org/";

    private static final String OTHER_HOST = "https://code.example.org/";

    private static final String MODULE = "src/CommonModules/Main/Module.bsl";

    private static final String OBJECT = "src/Catalogs/Goods/Goods.mdo";

    private static final String RANDOM = "AYxYz0123456789abcDE";

    private static final String UUID = "0a1b2c3d-1111-2222-3333-444455556666";

    private final FakeBindingClient client = new FakeBindingClient();

    private Path temp;

    private Path folder;

    @Before
    public void setUp() throws Exception
    {
        temp = Files.createTempDirectory("sonarq-finder-test").toRealPath();
        folder = project("work/conf");
        try (Git git = Git.init().setDirectory(temp.resolve("work").toFile()).call())
        {
            StoredConfig config = git.getRepository().getConfig();
            config.setString("remote", "origin", "url", "ssh://git@git.example.org:36287/group/sub/trade.git");
            config.save();
        }
    }

    @After
    public void tearDown()
    {
        TempDirectories.delete(temp);
    }

    private Path project(String path) throws IOException
    {
        Path root = temp.resolve(path);
        for (String file : new String[] {MODULE, OBJECT})
        {
            Files.createDirectories(root.resolve(file).getParent());
            Files.createFile(root.resolve(file));
        }
        return root;
    }

    private BindingProposal find() throws Exception
    {
        return new BindingFinder(client).find(folder, "TradeProject");
    }

    private static List<String> keys(BindingProposal proposal)
    {
        return proposal.candidates().stream().map(BindingCandidate::key).toList();
    }

    private void assertFound(BindingConfidence confidence, String key, BindingProposal proposal)
    {
        assertEquals(confidence, proposal.confidence());
        assertEquals(key, proposal.projectKey());
    }

    private void assertUsable(BindingConfidence confidence, BindingEvidence evidence, String key,
        BindingProposal proposal)
    {
        assertFound(confidence, key, proposal);
        assertEquals(evidence, proposal.evidence());
        assertTrue(proposal.isUsable());
    }

    private void assertSuggested(String key, BindingProposal proposal)
    {
        assertFound(BindingConfidence.LIKELY, key, proposal);
        assertEquals(BindingEvidence.NAME, proposal.evidence());
        assertFalse(proposal.isUsable());
        assertTrue(proposal.prefixCheck().passed());
        assertEquals(key, keys(proposal).get(0));
    }

    private void assertAmbiguous(BindingProposal proposal)
    {
        assertFound(BindingConfidence.AMBIGUOUS, "", proposal);
        assertNull(proposal.prefixCheck());
        assertFalse(proposal.isUsable());
    }

    @Test
    public void theBoundRepositoryConfirmsAProject() throws Exception
    {
        client.project("k1", "trade", "conf/" + MODULE, "conf/" + OBJECT).bound("k1", WEB + "group/sub/trade");
        BindingProposal proposal = find();
        assertUsable(BindingConfidence.CONFIRMED, BindingEvidence.REPOSITORY_ADDRESS, "k1", proposal);
        assertEquals("trade", proposal.projectName());
        assertEquals(new PrefixCheck(PrefixCheck.Outcome.PASSED, "conf", 2, 2), proposal.prefixCheck());
    }

    @Test
    public void aSingleNameIsOnlySuggestedWhenTheBindingIsUnknown() throws Exception
    {
        client.project("k1", "trade", "conf/" + MODULE);
        assertSuggested("k1", find());
        assertEquals(List.of("k1"), client.bindingRequests);
        assertEquals(List.of("trade", "TradeProject"), client.searches);
    }

    @Test
    public void theSamePathOnAnotherHostIsNotConfirmed() throws Exception
    {
        client.project("k1", "trade", "conf/" + MODULE).project("k2", "trade", "conf/" + MODULE)
            .bound("k1", OTHER_HOST + "group/sub/trade");
        assertUsable(BindingConfidence.LIKELY, BindingEvidence.KEY_PATH, "k1", find());

        client.bound("k2", "https://third.example.org/group/sub/trade");
        assertAmbiguous(find());
    }

    @Test
    public void theSamePathOnAnotherHostNeedsMatchingFiles() throws Exception
    {
        client.project("k1", "trade", "ext/" + MODULE).bound("k1", OTHER_HOST + "group/sub/trade");
        assertAmbiguous(find());
        client.project("k1", "trade");
        assertAmbiguous(find());
    }

    @Test
    public void theSameHostIsPreferredToAnotherOne() throws Exception
    {
        client.project("k1", "trade", "conf/" + MODULE).project("k2", "trade", "conf/" + MODULE)
            .bound("k1", OTHER_HOST + "group/sub/trade").bound("k2", WEB + "group/sub/trade");
        assertUsable(BindingConfidence.CONFIRMED, BindingEvidence.REPOSITORY_ADDRESS, "k2", find());
    }

    @Test
    public void aBoundProjectIsNotConfirmedWhileMoreProjectsAreUnread() throws Exception
    {
        client.pageSize = 1;
        client.project("k1", "trade", "conf/" + MODULE).bound("k1", WEB + "group/sub/trade");
        for (int i = 0; i < BindingFinder.MAX_SEARCH_PAGES; i++)
        {
            client.project("x" + i, "trade-extension-" + i);
        }
        assertAmbiguous(find());
    }

    @Test
    public void betterEvidenceUnderTheProjectNameBeatsAName() throws Exception
    {
        String own = "group_sub_trade_" + RANDOM;
        String stale = "group_sub_trade_" + UUID;
        client.project("k1", "trade", "conf/" + MODULE).project(own, "TradeProject", "conf/" + MODULE)
            .only("trade", "k1").only("TradeProject", own);
        assertUsable(BindingConfidence.LIKELY, BindingEvidence.KEY_PATH, own, find());

        client.project(stale, "TradeProject", "conf/" + MODULE).only("TradeProject", own, stale);
        assertAmbiguous(find());
    }

    @Test
    public void similarNamesAreNotMatches() throws Exception
    {
        client.project("k0", "Trade_old", "conf/" + MODULE).project("k1", "Trade", "conf/" + MODULE)
            .project("k2", "trade-suite", "conf/" + MODULE);
        BindingProposal proposal = find();
        assertSuggested("k1", proposal);
        assertEquals(List.of("k1", "k2", "k0"), keys(proposal));
        assertEquals(List.of("k1"), client.bindingRequests);
    }

    @Test
    public void onlySimilarNamesAreLeftToTheUser() throws Exception
    {
        client.project("k0", "Trade_old", "conf/" + MODULE);
        BindingProposal proposal = find();
        assertAmbiguous(proposal);
        assertEquals(List.of(new BindingCandidate("k0", "Trade_old", false)), proposal.candidates());
        assertEquals(List.of("trade", "TradeProject"), proposal.searchedNames());
    }

    @Test
    public void theMatchIsFoundOnALaterPage() throws Exception
    {
        client.pageSize = 10;
        for (int i = 0; i < 22; i++)
        {
            client.project("x" + i, "trade-extension-" + i, "conf/" + MODULE);
        }
        client.project("k1", "trade", "conf/" + MODULE);
        BindingProposal proposal = find();
        assertSuggested("k1", proposal);
        assertEquals("k1", keys(proposal).get(0));
        assertEquals(6, client.searches.size());
    }

    @Test
    public void aMatchIsNotLikelyWhileMoreProjectsAreUnread() throws Exception
    {
        client.pageSize = 1;
        client.project("k1", "trade", "conf/" + MODULE);
        for (int i = 0; i < BindingFinder.MAX_SEARCH_PAGES; i++)
        {
            client.project("x" + i, "trade-extension-" + i);
        }
        assertAmbiguous(find());
        assertEquals(2 * BindingFinder.MAX_SEARCH_PAGES, client.searches.size());
    }

    @Test
    public void severalSameNamesAreAmbiguous() throws Exception
    {
        client.project("k1", "trade", "conf/" + MODULE).project("k2", "trade", "conf/" + MODULE);
        BindingProposal proposal = find();
        assertAmbiguous(proposal);
        assertEquals(List.of("k1", "k2"), keys(proposal));
    }

    @Test
    public void theBindingChoosesBetweenSameNames() throws Exception
    {
        client.project("k1", "trade", "conf/" + MODULE).project("k2", "trade", "conf/" + MODULE)
            .bound("k2", WEB + "group/sub/trade.git");
        assertFound(BindingConfidence.CONFIRMED, "k2", find());
    }

    @Test
    public void aProjectOfAnotherRepositoryIsNotUsed() throws Exception
    {
        client.project("k1", "trade", "conf/" + MODULE).bound("k1", WEB + "other/trade");
        assertAmbiguous(find());
    }

    @Test
    public void aContextPathInTheWebAddressIsNotAnotherRepository() throws Exception
    {
        client.project("k1", "trade", "conf/" + MODULE).bound("k1", WEB + "git/group/sub/trade");
        assertSuggested("k1", find());
    }

    @Test
    public void theRepositoryPathInTheKeyChoosesBetweenGroups() throws Exception
    {
        String own = "group_sub_trade_" + RANDOM;
        client.project("other_trade_" + RANDOM, "trade", "conf/" + MODULE).project(own, "trade", "conf/" + MODULE);
        BindingProposal proposal = find();
        assertUsable(BindingConfidence.LIKELY, BindingEvidence.KEY_PATH, own, proposal);
        assertEquals(own, keys(proposal).get(0));
    }

    @Test
    public void theRepositoryPathInTheKeyIsEnoughForAnotherName() throws Exception
    {
        String own = "group_sub_trade_" + UUID;
        client.project(own, "Trade Management", "conf/" + MODULE);
        assertUsable(BindingConfidence.LIKELY, BindingEvidence.KEY_PATH, own, find());
    }

    @Test
    public void aShortSuffixInTheKeyNeedsTheName() throws Exception
    {
        client.project("group_sub_trade_AbC123", "trade", "conf/" + MODULE)
            .project("other_trade_AbC123", "trade", "conf/" + MODULE)
            .project("group_sub_trade_old", "Trade old", "conf/" + MODULE);
        assertUsable(BindingConfidence.LIKELY, BindingEvidence.KEY_PATH, "group_sub_trade_AbC123", find());
    }

    @Test
    public void aKeyOfASimilarRepositoryIsNotAMatch() throws Exception
    {
        client.project("group_sub_trade_old_" + RANDOM, "Trade old", "conf/" + MODULE);
        BindingProposal proposal = find();
        assertAmbiguous(proposal);
        assertEquals(false, proposal.candidates().get(0).exact());
    }

    @Test
    public void aKeyOfTheSameNameInAnotherGroupIsNotUsed() throws Exception
    {
        client.project("other_trade_" + RANDOM, "trade", "conf/" + MODULE);
        assertAmbiguous(find());
    }

    @Test
    public void twoKeysOfOneRepositoryAreAmbiguousUnlessOneIsBound() throws Exception
    {
        String stale = "group_sub_trade_" + RANDOM;
        String current = "group_sub_trade_" + UUID;
        client.project(stale, "trade", "conf/" + MODULE).project(current, "trade", "conf/" + MODULE);
        assertAmbiguous(find());

        client.bound(current, WEB + "group/sub/trade");
        assertFound(BindingConfidence.CONFIRMED, current, find());

        client.bound(stale, WEB + "group/sub/trade");
        assertAmbiguous(find());
    }

    @Test
    public void theFilesChooseBetweenProjectsOfOneRepository() throws Exception
    {
        client.project("k1", "trade", "ext/" + MODULE).project("k2", "trade", "conf/" + MODULE)
            .bound("k1", WEB + "group/sub/trade").bound("k2", WEB + "group/sub/trade");
        assertFound(BindingConfidence.CONFIRMED, "k2", find());
    }

    @Test
    public void otherFilesMakeAMatchAmbiguous() throws Exception
    {
        client.project("k1", "trade", "ext/" + MODULE, "README.md");
        assertAmbiguous(find());
        client.bound("k1", WEB + "group/sub/trade");
        assertAmbiguous(find());
    }

    @Test
    public void theScannerMayHaveRunInTheProjectFolder() throws Exception
    {
        client.project("k1", "trade", MODULE, OBJECT, "src/Gone/Gone.mdo");
        BindingProposal proposal = find();
        assertSuggested("k1", proposal);
        assertEquals(new PrefixCheck(PrefixCheck.Outcome.PASSED, "", 2, 3), proposal.prefixCheck());
    }

    @Test
    public void aServerWithoutFilesCannotVerifyThePrefix() throws Exception
    {
        client.project("k1", "trade");
        assertAmbiguous(find());
        client.bound("k1", WEB + "group/sub/trade");
        BindingProposal proposal = find();
        assertFound(BindingConfidence.CONFIRMED, "k1", proposal);
        assertEquals(new PrefixCheck(PrefixCheck.Outcome.NO_FILES, "conf", 0, 0), proposal.prefixCheck());
    }

    @Test
    public void theProjectNameIsTriedAfterTheRepositoryName() throws Exception
    {
        client.project("k1", "TradeProject", "conf/" + MODULE).only("trade");
        BindingProposal proposal = find();
        assertSuggested("k1", proposal);
        assertEquals(List.of("trade", "TradeProject"), proposal.searchedNames());
    }

    @Test
    public void theNameMayBeTheKey() throws Exception
    {
        client.project("trade", "Trade Management", "conf/" + MODULE);
        assertSuggested("trade", find());
    }

    @Test
    public void nothingFoundIsNone() throws Exception
    {
        BindingProposal proposal = find();
        assertFound(BindingConfidence.NONE, "", proposal);
        assertTrue(proposal.candidates().isEmpty());
        assertEquals(List.of("trade", "TradeProject"), proposal.searchedNames());
    }

    @Test
    public void aProjectOutsideGitIsFoundByItsName() throws Exception
    {
        folder = project("plain/TradeProject");
        client.project("k1", "TradeProject", MODULE);
        BindingProposal proposal = find();
        assertSuggested("k1", proposal);
        assertEquals("", proposal.prefixCheck().prefix());
        assertEquals(List.of("TradeProject"), client.searches);
        assertTrue(client.bindingRequests.isEmpty());
    }

    @Test
    public void tooManySameNamesAreNotCheckedOneByOne() throws Exception
    {
        for (int i = 0; i <= BindingFinder.MAX_EXACT_MATCHES; i++)
        {
            client.project("k" + i, "trade", "conf/" + MODULE);
        }
        assertAmbiguous(find());
        assertTrue(client.bindingRequests.isEmpty());
    }

    @Test
    public void aCyrillicPrefixIsVerified() throws Exception
    {
        folder = project("work/Расширения/Мой");
        client.project("k1", "trade", "Расширения/Мой/" + MODULE);
        assertEquals("Расширения/Мой", find().prefixCheck().prefix());
    }

    @Test
    public void aPrefixIsCheckedForAKnownKey() throws Exception
    {
        client.project("any", "Another name", "conf/" + MODULE, "README.md", "docs/index.md");
        assertEquals(new PrefixCheck(PrefixCheck.Outcome.PASSED, "conf", 1, 1),
            new BindingFinder(client).checkPrefix(folder, "any"));
    }

    @Test
    public void aSingleCommonFileDoesNotProveTheEmptyPrefix() throws Exception
    {
        Files.createFile(folder.resolve("README.md"));
        client.project("any", "Another name", "README.md", "ext/" + MODULE, "ext/" + OBJECT);
        assertEquals(new PrefixCheck(PrefixCheck.Outcome.FAILED, "conf", 0, 3),
            new BindingFinder(client).checkPrefix(folder, "any"));
    }

    @Test
    public void theProjectMayStartOnALaterPageOfFiles() throws Exception
    {
        List<String> paths = new ArrayList<>();
        for (int i = 0; i < 700; i++)
        {
            paths.add("another/file" + i + ".bsl");
        }
        paths.add("conf/" + MODULE);
        client.project("any", "Another name", paths.toArray(new String[0]));
        assertEquals("conf", new BindingFinder(client).checkPrefix(folder, "any").prefix());
        assertTrue(new BindingFinder(client).checkPrefix(folder, "any").passed());
    }

    @Test
    public void pathsOutOfTheProjectAreIgnored() throws Exception
    {
        client.project("any", "Another name", "conf/../conf/" + MODULE, "conf/../../work/conf/" + OBJECT);
        assertEquals(PrefixCheck.Outcome.FAILED,
            new BindingFinder(client).checkPrefix(folder, "any").outcome());
    }
}
