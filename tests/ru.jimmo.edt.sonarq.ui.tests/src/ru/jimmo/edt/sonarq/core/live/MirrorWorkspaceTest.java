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
        assertEquals("two files and the marker", 3L, files(mirror.root()));
        assertEquals("nothing is written into the project", before, files(source));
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
    public void mapsPathsBothWays() throws IOException
    {
        MirrorWorkspace mirror = new MirrorWorkspace(source, target);
        Path mirrored = mirror.toMirror(source.resolve(MODULE)).orElseThrow();
        assertEquals(mirror.root().resolve(MODULE), mirrored);
        assertEquals(Optional.of(source.resolve(MODULE)), mirror.toSource(mirrored));
        assertEquals(Optional.empty(), mirror.toMirror(source.resolve("../other/x.bsl")));
        assertEquals(Optional.empty(), mirror.toSource(source.resolve(MODULE)));
        assertEquals(Optional.empty(), MirrorWorkspace.resolve(mirror.root(), "../x.bsl"));
        assertEquals(Optional.empty(), MirrorWorkspace.resolve(mirror.root(), source.toString()));
        assertEquals(Optional.empty(), MirrorWorkspace.resolve(mirror.root(), ""));
    }

    @Test
    public void refusesForeignFolders() throws IOException
    {
        write(folder.resolve("documents/letter.txt"), "x");
        assertThrows(IOException.class, () -> new MirrorWorkspace(source, folder.resolve("documents")));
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
