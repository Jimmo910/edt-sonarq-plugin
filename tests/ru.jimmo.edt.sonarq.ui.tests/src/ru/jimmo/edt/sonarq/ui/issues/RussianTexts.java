/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

import ru.jimmo.edt.sonarq.ui.Messages;

/** Switches the texts of the plug-in to Russian, whatever the language of the test run is. */
public final class RussianTexts implements AutoCloseable
{
    private final Map<Field, Object> before = new HashMap<>();

    /** Replaces the texts until {@link #close()}. */
    public RussianTexts()
    {
        replace(IssuesMessages.class, load("issues_ru.properties"));
        replace(Messages.class, load("/ru/jimmo/edt/sonarq/ui/messages_ru.properties"));
    }

    private void replace(Class<?> messages, Properties russian)
    {
        try
        {
            for (Field field : messages.getFields())
            {
                if (russian.containsKey(field.getName()))
                {
                    before.put(field, field.get(null));
                    field.set(null, russian.getProperty(field.getName()));
                }
            }
        }
        catch (IllegalAccessException e)
        {
            throw new AssertionError(e);
        }
    }

    static Properties load(String name)
    {
        try (InputStream in = IssuesMessages.class.getResourceAsStream(name))
        {
            Properties properties = new Properties();
            properties.load(in);
            return properties;
        }
        catch (IOException e)
        {
            throw new AssertionError(e);
        }
    }

    @Override
    public void close()
    {
        before.forEach((field, value) ->
        {
            try
            {
                field.set(null, value);
            }
            catch (IllegalAccessException e)
            {
                throw new AssertionError(e);
            }
        });
    }
}
