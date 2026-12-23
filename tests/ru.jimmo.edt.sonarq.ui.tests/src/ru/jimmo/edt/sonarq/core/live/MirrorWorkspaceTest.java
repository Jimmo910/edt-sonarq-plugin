/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeNoException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.stream.Stream;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ru.jimmo.edt.sonarq.core.anchors.TempDirectories;

/** Tests {@link MirrorWorkspace}. */
public class MirrorWorkspaceTest
{
    private static final String METADATA = "CommonModules/ОбщийМодуль/ОбщийМодуль.mdo";
    private static final String MODULE = "CommonModules/ОбщийМодуль/Module.bsl";

    private Path folder;
    private Path source;
    private Path target;

    @Before
    public void setUp() throws IOException
    {
        folder = Files.createTempDirectory("sonarq-mirror").toRealPath();
        source = folder.resolve("src");
        target = folder.resolve("state/mirror");
        write(source.resolve(METADATA), "<mdclass:CommonModule/>");
        write(source.resolve(MODULE), "Процедура А() КонецПроцедуры");
        write(source.resolve("CommonModules/ОбщийМодуль/Form.form"), "form");
        write(source.resolve(".git/x.mdo"), "hidden");
    }

    @After
    public void tearDown()
    {
        TempDirectories.delete(folder);
    }

    private static void write(Path file, String content) throws IOException
    {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private static MirrorChanges refresh(MirrorWorkspace mirror) throws IOException
    {
        return mirror.refresh(() -> false);
    }

    private static long files(Path root) throws IOException
    {
        try (Stream<Path> walk = Files.walk(root))
        {
            return walk.filter(Files::isRegularFile).count();
        }
    }

    @Test
    public void copiesMetadataAndEmptiesModules() throws IOException
    {
        long before = files(source);
        MirrorWorkspace mirror = new MirrorWorkspace(source, target);
        assertEquals(new MirrorChanges(1, 1, 0), refresh(mirror));

        assertEquals("<mdclass:CommonModule/>", Files.readString(mirror.root().resolve(METADATA)));
        assertEquals(0L, Files.size(mirror.root().resolve(MODULE)));
        assertEquals("the form is left out", 2L, files(mirror.root()));
        assertEquals("nothing but the marker is beside them", 3L, files(target));
        assertEquals("nothing is written into the project", before, files(source));
    }

    /** The server reads the metadata of a project only from a folder of this name. */
    @Test
    public void putsTheFilesIntoTheFolderTheServerReads() throws IOException
    {
        Path other = folder.resolve("sources");
        Files.move(source, other);
        MirrorWorkspace mirror = new MirrorWorkspace(other, target);
        refresh(mirror);
        assertEquals(target.resolve("src"), mirror.root());
        assertTrue(Files.exists(target.resolve("src").resolve(METADATA)));
    }

    /** Earlier versions put the files beside the marker. */
    @Test
    public void replacesTheMirrorOfAnEarlierVersion() throws IOException
    {
        write(target.resolve(MirrorWorkspace.MARKER_NAME), "");
        write(target.resolve(METADATA), "<mdclass:CommonModule/>");
        write(target.resolve(MODULE), "");
        MirrorWorkspace mirror = new MirrorWorkspace(source, target);
        assertTrue(refresh(mirror).any());
        assertFalse(Files.exists(target.resolve("CommonModules")));
        assertEquals(2L, files(mirror.root()));
        assertFalse(refresh(mirror).any());
    }

    @Test
    public void theMirrorOfAnEmptyProjectIsAFolder() throws IOException
    {
        MirrorWorkspace mirror = new MirrorWorkspace(Files.createDirectories(folder.resolve("empty")), target);
        assertFalse(refresh(mirror).any());
        assertFalse(refresh(mirror).any());
        assertTrue(Files.isDirectory(mirror.root()));
    }

    @Test
    public void updatesOnlyWhatHasChanged() throws IOException
    {
        refresh(new MirrorWorkspace(source, target));
        MirrorWorkspace mirror = new MirrorWorkspace(source, target);
        assertFalse(refresh(mirror).any());

        write(source.resolve(MODULE), "другой текст");
        assertFalse("the text of a module does not matter", refresh(mirror).any());

        write(source.resolve(METADATA), "<mdclass:CommonModule name=\"x\"/>");
        write(source.resolve("Catalogs/Товары/Товары.mdo"), "<mdclass:Catalog/>");
        assertEquals(new MirrorChanges(2, 0, 0), refresh(mirror));
        assertEquals("<mdclass:CommonModule name=\"x\"/>", Files.readString(mirror.root().resolve(METADATA)));

        FileTime later = FileTime.fromMillis(Files.getLastModifiedTime(source.resolve(METADATA)).toMillis() + 5000L);
        Files.setLastModifiedTime(source.resolve(METADATA), later);
        assertEquals("the same size, another time", 1, refresh(mirror).copied());
    }

    @Test
    public void removesWhatHasDisappeared() throws IOException
    {
        write(source.resolve("Catalogs/Товары/Товары.mdo"), "x");
        MirrorWorkspace mirror = new MirrorWorkspace(source, target);
        refresh(mirror);
        TempDirectories.delete(source.resolve("Catalogs"));
        Files.delete(source.resolve(MODULE));

        assertTrue(refresh(mirror).any());
        assertFalse(Files.exists(mirror.root().resolve("Catalogs")));
        assertFalse(Files.exists(mirror.root().resolve(MODULE)));
        assertTrue(Files.exists(mirror.root().resolve(METADATA)));
    }

    @Test
    public void doesNotFollowLinks() throws IOException
    {
        Path outside = folder.resolve("outside");
        write(outside.resolve("secret.mdo"), "secret");
        try
        {
            Files.createSymbolicLink(source.resolve("Linked"), outside);
            Files.createSymbolicLink(source.resolve("linked.mdo"), outside.resolve("secret.mdo"));
        }
        catch (IOException | UnsupportedOperationException e)
        {
            assumeNoException(e);
        }
        MirrorWorkspace mirror = new MirrorWorkspace(source, target);
        refresh(mirror);
        assertFalse(Files.exists(mirror.root().resolve("Linked"), LinkOption.NOFOLLOW_LINKS));
        assertFalse(Files.exists(mirror.root().resolve("linked.mdo"), LinkOption.NOFOLLOW_LINKS));

        // A link planted in the mirror must neither be written through nor lead the removal outside.
        TempDirectories.delete(mirror.root().resolve("CommonModules"));
        Files.createSymbolicLink(mirror.root().resolve("CommonModules"), outside);
        refresh(mirror);
        assertEquals(1L, files(outside));
        assertFalse(Files.isSymbolicLink(mirror.root().resolve("CommonModules")));
        assertTrue(Files.exists(mirror.root().resolve(METADATA)));
    }

    @Test
    public void refusesRedirectedMirror() throws IOException
    {
        MirrorWorkspace mirror = new MirrorWorkspace(source, target);
        refresh(mirror);
        // Another mirror with a marker of its own, reached through a link in the place of a folder above.
        Path other = folder.resolve("other");
        write(other.resolve("mirror/" + MirrorWorkspace.MARKER_NAME), "");
        write(other.resolve("mirror/letter.txt"), "x");
        Files.move(target.getParent(), folder.resolve("moved"));
        createLink(target.getParent(), other);

        assertThrows(NotAMirrorException.class, () -> refresh(mirror));
        assertEquals("nothing is deleted or written", 2L, files(other));
    }

    @Test
    public void refusesLinkInPlaceOfTheMirror() throws IOException
    {
        MirrorWorkspace mirror = new MirrorWorkspace(source, target);
        refresh(mirror);
        Path moved = folder.resolve("moved");
        Files.move(target, moved);
        createLink(target, moved);

        assertThrows(NotAMirrorException.class, () -> refresh(mirror));
        assertTrue("the link is not deleted", Files.isSymbolicLink(target));
        assertEquals(3L, files(moved));
    }

    @Test
    public void refusesMirrorWithoutMarker() throws IOException
    {
        MirrorWorkspace mirror = new MirrorWorkspace(source, target);
        refresh(mirror);
        write(target.resolve("letter.txt"), "x");
        Files.move(target.resolve(MirrorWorkspace.MARKER_NAME), folder.resolve("marker"));
        assertThrows(NotAMirrorException.class, () -> refresh(mirror));
        assertTrue(Files.exists(target.resolve("letter.txt")));

        Files.move(folder.resolve("marker"), target.resolve(MirrorWorkspace.MARKER_NAME));
        refresh(mirror);
        Files.move(target, folder.resolve("moved"));
        assertThrows("the folder is gone", NotAMirrorException.class, () -> refresh(mirror));
        assertFalse(Files.exists(target));
    }

    /** The mirror is moved away while the sources are being read. */
    @Test
    public void refusesMirrorReplacedDuringTheScan() throws IOException
    {
        MirrorWorkspace mirror = new MirrorWorkspace(source, target);
        refresh(mirror);
        Path moved = folder.resolve("moved");
        assertThrows(NotAMirrorException.class, () -> mirror.refresh(() ->
        {
            try
            {
                if (!Files.exists(moved))
                {
                    Files.move(target, moved);
                    write(target.resolve("letter.txt"), "x");
                }
            }
            catch (IOException e)
            {
                throw new UncheckedIOException(e);
            }
            return false;
        }));
        assertTrue(Files.exists(target.resolve("letter.txt")));
        assertEquals(1L, files(target));
    }

    private static void createLink(Path link, Path to)
    {
        try
        {
            Files.createSymbolicLink(link, to);
        }
        catch (IOException | UnsupportedOperationException e)
        {
            assumeNoException(e);
        }
    }

    @Test
    public void resolvesOnlyPathsInside() throws IOException
    {
        MirrorWorkspace mirror = new MirrorWorkspace(source, target);
        assertEquals(Optional.of(mirror.root().resolve(MODULE)), MirrorWorkspace.resolve(mirror.root(), MODULE));
        assertEquals(Optional.empty(), MirrorWorkspace.resolve(mirror.root(), "../x.bsl"));
        assertEquals(Optional.empty(), MirrorWorkspace.resolve(mirror.root(), source.toString()));
        assertEquals(Optional.empty(), MirrorWorkspace.resolve(mirror.root(), ""));
    }

    @Test
    public void refusesForeignFolders() throws IOException
    {
        write(folder.resolve("documents/letter.txt"), "x");
        assertThrows(NotAMirrorException.class,
            () -> new MirrorWorkspace(source, folder.resolve("documents")));
        assertThrows(IOException.class, () -> new MirrorWorkspace(source, source.resolve("CommonModules")));
        assertThrows(IOException.class, () -> new MirrorWorkspace(source, folder));
        assertTrue(Files.exists(folder.resolve("documents/letter.txt")));
    }

    @Test
    public void continuesAfterCancellation() throws IOException
    {
        MirrorWorkspace mirror = new MirrorWorkspace(source, target);
        assertThrows(CancellationException.class, () -> mirror.refresh(() -> true));
        assertEquals(new MirrorChanges(1, 1, 0), refresh(mirror));
    }
}
