/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui;

import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.IntStream;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.ImageLoader;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

/** Writes pictures of the user interface into {@code target/view-shots}, to be looked at by people. */
public final class Pictures
{
    private static final Path FOLDER = Path.of("target", "view-shots").toAbsolutePath();

    private Pictures()
    {
    }

    /** Lets the toolkit lay out and paint for a while. */
    public static void settle(Display display, long millis)
    {
        long end = System.nanoTime() + millis * 1_000_000;
        while (System.nanoTime() < end)
        {
            if (!display.readAndDispatch())
            {
                try
                {
                    Thread.sleep(5);
                }
                catch (InterruptedException e)
                {
                    throw new AssertionError(e);
                }
            }
        }
    }

    /** Saves what the window shows. Checks only that it is not empty. */
    public static void save(Shell shell, String name) throws IOException
    {
        Point size = shell.getSize();
        Image image = new Image(shell.getDisplay(), size.x, size.y);
        GC gc = new GC(shell);
        gc.copyArea(image, 0, 0);
        gc.dispose();
        ImageData data = image.getImageData();
        image.dispose();
        assertTrue(name + " is empty", colours(data) > 5);
        Files.createDirectories(FOLDER);
        ImageLoader loader = new ImageLoader();
        loader.data = new ImageData[] { data };
        loader.save(FOLDER.resolve(name + ".png").toString(), SWT.IMAGE_PNG);
    }

    private static long colours(ImageData data)
    {
        return IntStream.range(0, data.width * data.height / 7)
            .map(i -> data.getPixel(i * 7 % data.width, i * 7 / data.width)).distinct().count();
    }
}
