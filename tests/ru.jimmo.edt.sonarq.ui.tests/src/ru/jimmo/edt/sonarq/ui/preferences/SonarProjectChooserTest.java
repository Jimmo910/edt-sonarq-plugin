/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.preferences;

import static org.junit.Assert.assertEquals;

import java.util.List;
import java.util.stream.Stream;

import org.junit.Test;

import ru.jimmo.edt.sonarq.core.binding.BindingCandidate;

/** Tests for the parts of {@link SonarProjectChooser} that need no display. */
public class SonarProjectChooserTest
{
    @Test
    public void theLabelsKeepTheOrderOfTheProjects()
    {
        List<BindingCandidate> candidates = List.of(new BindingCandidate("z", "trade", true),
            new BindingCandidate("b", "trade", true), new BindingCandidate("a", "another trade", false));
        List<String> labels = candidates.stream().map(SonarProjectChooser::label).toList();
        assertEquals(List.of("trade (z)", "trade (b)", "another trade (a)"), labels);
        assertEquals(labels,
            Stream.of("another trade (a)", "trade (b)", "trade (z)")
                .sorted(SonarProjectChooser.order(candidates)).toList());
    }
}
